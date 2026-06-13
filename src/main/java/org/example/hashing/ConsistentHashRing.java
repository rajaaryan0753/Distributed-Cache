package org.example.hashing;

import org.example.model.CacheNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

public class ConsistentHashRing {

    public static final int DEFAULT_VIRTUAL_NODES = 150;

    private final NavigableMap<Long, CacheNode> ring = new TreeMap<>();
    private final int virtualNodesPerNode;

    public ConsistentHashRing() {
        this(DEFAULT_VIRTUAL_NODES);
    }

    public ConsistentHashRing(int virtualNodesPerNode) {
        if (virtualNodesPerNode <= 0) {
            throw new IllegalArgumentException("virtualNodesPerNode must be positive");
        }
        this.virtualNodesPerNode = virtualNodesPerNode;
    }

    public void addNode(CacheNode node) {
        Objects.requireNonNull(node, "node");
        for (int i = 0; i < virtualNodesPerNode; i++) {
            String virtualKey = node.getId() + "#" + i;
            ring.put(hash(virtualKey), node);
        }
    }

    public void removeNode(CacheNode node) {
        Objects.requireNonNull(node, "node");
        for (int i = 0; i < virtualNodesPerNode; i++) {
            String virtualKey = node.getId() + "#" + i;
            ring.remove(hash(virtualKey));
        }
    }

    public CacheNode getPrimaryNode(String key) {
        ensureRingNotEmpty();
        Map.Entry<Long, CacheNode> entry = ring.ceilingEntry(hash(key));
        if (entry == null) {
            entry = ring.firstEntry();
        }
        return entry.getValue();
    }

    public List<CacheNode> getNodesForKey(String key, int count) {
        ensureRingNotEmpty();
        if (count <= 0) {
            return List.of();
        }

        List<CacheNode> result = new ArrayList<>();
        Set<String> seenNodeIds = new HashSet<>();
        Long searchToken = hash(key);

        while (result.size() < count && seenNodeIds.size() < getPhysicalNodeCount()) {
            Map.Entry<Long, CacheNode> entry = ring.ceilingEntry(searchToken);
            if (entry == null) {
                entry = ring.firstEntry();
            }

            CacheNode node = entry.getValue();
            searchToken = entry.getKey() + 1;

            if (seenNodeIds.add(node.getId())) {
                result.add(node);
            }
        }

        return result;
    }

    public int getPhysicalNodeCount() {
        Set<String> nodeIds = new HashSet<>();
        for (CacheNode node : ring.values()) {
            nodeIds.add(node.getId());
        }
        return nodeIds.size();
    }

    public boolean isEmpty() {
        return ring.isEmpty();
    }

    private void ensureRingNotEmpty() {
        if (ring.isEmpty()) {
            throw new IllegalStateException("No nodes in the hash ring");
        }
    }

    private long hash(String key) {
        try {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            byte[] hashBytes = digest.digest(key.getBytes(StandardCharsets.UTF_8));
            long hash = 0;
            for (int i = 0; i < 8; i++) {
                hash = (hash << 8) | (hashBytes[i] & 0xffL);
            }
            return hash;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 not available", e);
        }
    }
}
