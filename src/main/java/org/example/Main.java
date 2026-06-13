package org.example;

import org.example.eviction.EvictionPolicyType;
import org.example.hashing.ConsistentHashRing;
import org.example.model.CacheEntry;
import org.example.model.CacheNode;
import org.example.model.ReadResult;
import org.example.model.VersionedValue;
import org.example.replication.ReplicationConfig;
import org.example.service.CacheService;
import org.example.storage.BoundedStorageEngine;

import java.util.stream.Collectors;

public class Main {
    public static void main(String[] args) {
        ReplicationConfig config = new ReplicationConfig(3, 2, 2);

        demonstrateHintedHandoff(config);
        System.out.println();
        demonstrateReadRepair(config);
        System.out.println();
        demonstrateEviction();
        System.out.println();
        demonstrateConflict(config);
    }

    private static void demonstrateEviction() {
        BoundedStorageEngine storage = new BoundedStorageEngine(2, EvictionPolicyType.LRU);

        System.out.println("=== Phase 5: LRU eviction (capacity=2) ===");
        storage.put("a", new CacheEntry("1", Long.MAX_VALUE));
        storage.put("b", new CacheEntry("2", Long.MAX_VALUE));
        storage.get("a");
        storage.put("c", new CacheEntry("3", Long.MAX_VALUE));

        System.out.println("Keys after inserting a, b, touching a, then inserting c: "
                + (storage.get("a") != null ? "a " : "")
                + (storage.get("b") != null ? "b " : "")
                + (storage.get("c") != null ? "c" : ""));
        System.out.println("Size: " + storage.getSize() + "/" + storage.getMaxCapacity());
    }

    private static void demonstrateHintedHandoff(ReplicationConfig config) {
        ConsistentHashRing ring = new ConsistentHashRing();
        CacheService cacheService = new CacheService(ring, config);

        CacheNode nodeA = new CacheNode("node-a", "127.0.0.1", 8001);
        CacheNode nodeB = new CacheNode("node-b", "127.0.0.1", 8002);
        CacheNode nodeC = new CacheNode("node-c", "127.0.0.1", 8003);
        CacheNode nodeD = new CacheNode("node-d", "127.0.0.1", 8004);

        cacheService.registerNode(nodeA);
        cacheService.registerNode(nodeB);
        cacheService.registerNode(nodeC);
        cacheService.registerNode(nodeD);

        String key = "user:1";
        CacheNode failedReplica = cacheService.getReplicaNodes(key).get(0);

        System.out.println("=== Phase 4: Hinted handoff ===");
        System.out.println("Replicas for " + key + ": " + formatReplicaIds(cacheService, key));
        System.out.println("Marking " + failedReplica.getId() + " temporarily unavailable");

        cacheService.markNodeUnavailable(failedReplica);
        cacheService.put(key, "bob");

        System.out.println("Value on failed replica: " + cacheService.getVersionOnNode(key, failedReplica).orElse(null));
        System.out.println("Pending hints for failed replica: " + cacheService.hasPendingHints(failedReplica));
        System.out.println("Read while node is down: " + cacheService.read(key).getValue());

        cacheService.markNodeAvailable(failedReplica);
        System.out.println("Replayed hints after recovery: " + cacheService.getVersionOnNode(key, failedReplica).orElse(null));
    }

    private static void demonstrateReadRepair(ReplicationConfig config) {
        ConsistentHashRing ring = new ConsistentHashRing();
        CacheService cacheService = new CacheService(ring, config);

        CacheNode nodeA = new CacheNode("node-a", "127.0.0.1", 9001);
        CacheNode nodeB = new CacheNode("node-b", "127.0.0.1", 9002);
        CacheNode nodeC = new CacheNode("node-c", "127.0.0.1", 9003);

        cacheService.registerNode(nodeA);
        cacheService.registerNode(nodeB);
        cacheService.registerNode(nodeC);

        String key = "session:42";
        cacheService.put(key, "active-session");

        CacheNode staleReplica = cacheService.getReplicaNodes(key).get(1);
        cacheService.removeFromNode(staleReplica, key);

        System.out.println("=== Phase 4: Read repair ===");
        System.out.println("Stale replica before read: " + cacheService.isStoredOnNode(key, staleReplica));
        cacheService.read(key);
        System.out.println("Stale replica after read:  " + cacheService.isStoredOnNode(key, staleReplica));
        System.out.println("Repaired value: " + cacheService.getVersionOnNode(key, staleReplica).orElse(null));
    }

    private static void demonstrateConflict(ReplicationConfig config) {
        ConsistentHashRing ring = new ConsistentHashRing();
        CacheService cacheService = new CacheService(ring, config);

        CacheNode nodeA = new CacheNode("node-a", "127.0.0.1", 9101);
        CacheNode nodeB = new CacheNode("node-b", "127.0.0.1", 9102);
        CacheNode nodeC = new CacheNode("node-c", "127.0.0.1", 9103);

        cacheService.registerNode(nodeA);
        cacheService.registerNode(nodeB);
        cacheService.registerNode(nodeC);

        String key = "cart:1";

        System.out.println("=== Phase 3: Vector clocks (conflict detection) ===");
        System.out.println("Simulating concurrent writes during a partition...");

        cacheService.putLocal(nodeA, key, "item-A");
        cacheService.putLocal(nodeB, key, "item-B");

        System.out.println("node-a version: " + cacheService.getVersionOnNode(key, nodeA).orElse(null));
        System.out.println("node-b version: " + cacheService.getVersionOnNode(key, nodeB).orElse(null));

        ReadResult result = cacheService.read(key);
        System.out.println("Read status: " + result.getStatus());
        if (result.getStatus() == ReadResult.Status.CONFLICT) {
            String siblings = result.getSiblings().stream()
                    .map(VersionedValue::toString)
                    .collect(Collectors.joining(" | "));
            System.out.println("Sibling versions: " + siblings);
        }
    }

    private static String formatReplicaIds(CacheService cacheService, String key) {
        return cacheService.getReplicaNodes(key).stream()
                .map(CacheNode::getId)
                .collect(Collectors.joining(", "));
    }
}
