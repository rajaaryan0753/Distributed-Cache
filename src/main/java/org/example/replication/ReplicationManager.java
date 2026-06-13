package org.example.replication;

import org.example.hashing.ConsistentHashRing;
import org.example.model.CacheEntry;
import org.example.model.CacheNode;
import org.example.model.ClockRelation;
import org.example.model.ReadResult;
import org.example.model.VectorClock;
import org.example.model.VersionedValue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

public class ReplicationManager {

    private final ConsistentHashRing ring;
    private final ReplicationConfig config;
    private final NodeAvailabilityTracker availability;
    private final HintedHandoffStore hintedHandoffStore;

    public ReplicationManager(ConsistentHashRing ring, ReplicationConfig config) {
        this(ring, config, new NodeAvailabilityTracker(), new HintedHandoffStore());
    }

    public ReplicationManager(ConsistentHashRing ring,
                              ReplicationConfig config,
                              NodeAvailabilityTracker availability,
                              HintedHandoffStore hintedHandoffStore) {
        this.ring = Objects.requireNonNull(ring, "ring");
        this.config = Objects.requireNonNull(config, "config");
        this.availability = Objects.requireNonNull(availability, "availability");
        this.hintedHandoffStore = Objects.requireNonNull(hintedHandoffStore, "hintedHandoffStore");
    }

    public List<CacheNode> getReplicaNodes(String key) {
        int replicaCount = Math.min(config.getReplicaCount(), ring.getPhysicalNodeCount());
        return ring.getNodesForKey(key, replicaCount);
    }

    public void markNodeUnavailable(CacheNode node) {
        availability.markUnavailable(node);
    }

    public void markNodeAvailable(CacheNode node) {
        availability.markAvailable(node);
        replayHintsForNode(node);
    }

    public void replayHintsForNode(CacheNode recoveredNode) {
        List<HintedEntry> hints = hintedHandoffStore.drainHintsForTarget(recoveredNode.getId());
        for (HintedEntry hint : hints) {
            recoveredNode.getStorageEngine().put(hint.getKey(), hint.getEntry());
        }
    }

    public boolean hasPendingHints(CacheNode node) {
        return hintedHandoffStore.hasHintsForTarget(node.getId());
    }

    public int getPendingHintCount(CacheNode node) {
        return hintedHandoffStore.getHintCountForTarget(node.getId());
    }

    public void replicatePut(String key, String value, long expiryTime, CacheNode coordinator) {
        Objects.requireNonNull(coordinator, "coordinator");

        CacheEntry existing = coordinator.getStorageEngine().get(key);
        VectorClock vectorClock = existing == null
                ? new VectorClock()
                : existing.getVectorClock();
        vectorClock = vectorClock.increment(coordinator.getId());

        CacheEntry entry = new CacheEntry(value, expiryTime, vectorClock);
        writeWithHintedHandoff(key, entry);
    }

    public void putLocal(CacheNode node, String key, String value, long expiryTime) {
        Objects.requireNonNull(node, "node");

        CacheEntry existing = node.getStorageEngine().get(key);
        VectorClock vectorClock = existing == null
                ? new VectorClock()
                : existing.getVectorClock();
        vectorClock = vectorClock.increment(node.getId());

        node.getStorageEngine().put(key, new CacheEntry(value, expiryTime, vectorClock));
    }

    public ReadResult replicateGet(String key) {
        List<CacheNode> replicas = getReplicaNodes(key);
        List<CacheEntry> collected = collectVersions(key, replicas);

        if (collected.isEmpty()) {
            return ReadResult.notFound();
        }

        List<CacheEntry> siblings = pruneDominatedVersions(collected);
        if (siblings.size() == 1) {
            CacheEntry winner = siblings.get(0);
            readRepair(key, replicas, winner);
            return ReadResult.found(toVersionedValue(winner));
        }

        List<VersionedValue> concurrentVersions = siblings.stream()
                .map(this::toVersionedValue)
                .toList();
        return ReadResult.conflict(concurrentVersions);
    }

    public Optional<String> replicateGetSimple(String key) {
        ReadResult result = replicateGet(key);
        if (result.getStatus() == ReadResult.Status.FOUND) {
            return Optional.of(result.getValue().getValue());
        }
        return Optional.empty();
    }

    public boolean replicateDelete(String key) {
        List<CacheNode> replicas = getReplicaNodes(key);
        int successes = 0;

        for (CacheNode node : replicas) {
            if (!availability.isAvailable(node)) {
                continue;
            }
            if (node.getStorageEngine().get(key) != null) {
                node.getStorageEngine().delete(key);
                successes++;
            }
        }

        return successes > 0;
    }

    public void removeFromNode(CacheNode node, String key) {
        node.getStorageEngine().delete(key);
    }

    public boolean isStoredOnNode(String key, CacheNode node) {
        CacheEntry entry = node.getStorageEngine().get(key);
        return entry != null && !entry.isExpired();
    }

    public Optional<VersionedValue> getVersionOnNode(String key, CacheNode node) {
        CacheEntry entry = node.getStorageEngine().get(key);
        if (entry == null || entry.isExpired()) {
            return Optional.empty();
        }
        return Optional.of(toVersionedValue(entry));
    }

    private void writeWithHintedHandoff(String key, CacheEntry entry) {
        List<CacheNode> preferenceList = getReplicaNodes(key);
        List<CacheNode> hintCandidates = getHintCandidates(key, preferenceList);
        int hintCandidateIndex = 0;
        int successes = 0;

        for (CacheNode replica : preferenceList) {
            if (availability.isAvailable(replica)) {
                replica.getStorageEngine().put(key, entry);
                successes++;
                continue;
            }

            if (hintCandidateIndex >= hintCandidates.size()) {
                continue;
            }

            CacheNode hintNode = hintCandidates.get(hintCandidateIndex++);
            hintedHandoffStore.addHint(hintNode, replica.getId(), key, entry);
            successes++;
        }

        if (successes < effectiveWriteQuorum(preferenceList.size())) {
            throw new QuorumException(
                    "Write quorum not met for key '" + key + "': " + successes + "/" + config.getWriteQuorum());
        }
    }

    private List<CacheNode> getHintCandidates(String key, List<CacheNode> preferenceList) {
        Set<String> preferenceIds = preferenceList.stream()
                .map(CacheNode::getId)
                .collect(Collectors.toCollection(HashSet::new));

        List<CacheNode> candidates = new ArrayList<>();
        List<CacheNode> ringWalk = ring.getNodesForKey(key, ring.getPhysicalNodeCount());

        for (CacheNode node : ringWalk) {
            if (preferenceIds.contains(node.getId())) {
                continue;
            }
            if (!availability.isAvailable(node)) {
                continue;
            }
            candidates.add(node);
        }

        return candidates;
    }

    private List<CacheEntry> collectVersions(String key, List<CacheNode> replicas) {
        List<CacheEntry> collected = new ArrayList<>();

        for (CacheNode node : replicas) {
            if (!availability.isAvailable(node)) {
                continue;
            }

            CacheEntry entry = node.getStorageEngine().get(key);
            if (entry == null) {
                continue;
            }
            if (entry.isExpired()) {
                node.getStorageEngine().delete(key);
                continue;
            }
            collected.add(entry);
        }

        return collected;
    }

    private void readRepair(String key, List<CacheNode> replicas, CacheEntry winner) {
        for (CacheNode replica : replicas) {
            if (!availability.isAvailable(replica)) {
                continue;
            }

            CacheEntry local = replica.getStorageEngine().get(key);
            if (shouldRepair(local, winner)) {
                replica.getStorageEngine().put(key, winner);
            }
        }
    }

    private boolean shouldRepair(CacheEntry local, CacheEntry winner) {
        if (local == null || local.isExpired()) {
            return true;
        }
        ClockRelation relation = winner.getVectorClock().compare(local.getVectorClock());
        return relation == ClockRelation.AFTER;
    }

    private List<CacheEntry> pruneDominatedVersions(List<CacheEntry> versions) {
        List<CacheEntry> uniqueVersions = dedupeByClock(versions);
        List<CacheEntry> survivors = new ArrayList<>();

        for (CacheEntry candidate : uniqueVersions) {
            boolean dominated = false;
            for (CacheEntry other : uniqueVersions) {
                if (candidate == other) {
                    continue;
                }
                if (other.getVectorClock().compare(candidate.getVectorClock()) == ClockRelation.AFTER) {
                    dominated = true;
                    break;
                }
            }
            if (!dominated) {
                survivors.add(candidate);
            }
        }

        return survivors;
    }

    private List<CacheEntry> dedupeByClock(List<CacheEntry> versions) {
        List<CacheEntry> unique = new ArrayList<>();
        for (CacheEntry entry : versions) {
            boolean seen = false;
            for (CacheEntry existing : unique) {
                if (existing.getVectorClock().equals(entry.getVectorClock())
                        && existing.getValue().equals(entry.getValue())) {
                    seen = true;
                    break;
                }
            }
            if (!seen) {
                unique.add(entry);
            }
        }
        return unique;
    }

    private VersionedValue toVersionedValue(CacheEntry entry) {
        return new VersionedValue(entry.getValue(), entry.getVectorClock());
    }

    private int effectiveWriteQuorum(int availableReplicas) {
        return Math.min(config.getWriteQuorum(), availableReplicas);
    }

    private int effectiveReadQuorum(int availableReplicas) {
        return Math.min(config.getReadQuorum(), availableReplicas);
    }
}
