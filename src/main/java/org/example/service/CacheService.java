package org.example.service;

import org.example.hashing.ConsistentHashRing;
import org.example.model.CacheNode;
import org.example.model.ReadResult;
import org.example.model.VersionedValue;
import org.example.replication.ReplicationConfig;
import org.example.replication.ReplicationManager;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class CacheService {

    private final ConsistentHashRing ring;
    private final ReplicationManager replicationManager;

    public CacheService(ConsistentHashRing ring) {
        this(ring, ReplicationConfig.DEFAULT);
    }

    public CacheService(ConsistentHashRing ring, ReplicationConfig config) {
        this.ring = Objects.requireNonNull(ring, "ring");
        this.replicationManager = new ReplicationManager(ring, config);
    }

    public void registerNode(CacheNode node) {
        ring.addNode(node);
    }

    public void deregisterNode(CacheNode node) {
        ring.removeNode(node);
    }

    public void markNodeUnavailable(CacheNode node) {
        replicationManager.markNodeUnavailable(node);
    }

    public void markNodeAvailable(CacheNode node) {
        replicationManager.markNodeAvailable(node);
    }

    public boolean hasPendingHints(CacheNode node) {
        return replicationManager.hasPendingHints(node);
    }

    public void put(String key, String value) {
        put(key, value, Long.MAX_VALUE);
    }

    public void put(String key, String value, long ttlMillis) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        if (ttlMillis <= 0) {
            throw new IllegalArgumentException("ttlMillis must be positive");
        }

        long expiryTime = ttlMillis == Long.MAX_VALUE
                ? Long.MAX_VALUE
                : System.currentTimeMillis() + ttlMillis;
        CacheNode coordinator = ring.getPrimaryNode(key);
        replicationManager.replicatePut(key, value, expiryTime, coordinator);
    }

    public ReadResult read(String key) {
        Objects.requireNonNull(key, "key");
        return replicationManager.replicateGet(key);
    }

    public Optional<String> get(String key) {
        return replicationManager.replicateGetSimple(key);
    }

    public void putLocal(CacheNode node, String key, String value) {
        putLocal(node, key, value, Long.MAX_VALUE);
    }

    public void putLocal(CacheNode node, String key, String value, long ttlMillis) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        if (ttlMillis <= 0) {
            throw new IllegalArgumentException("ttlMillis must be positive");
        }

        long expiryTime = ttlMillis == Long.MAX_VALUE
                ? Long.MAX_VALUE
                : System.currentTimeMillis() + ttlMillis;
        replicationManager.putLocal(node, key, value, expiryTime);
    }

    public boolean delete(String key) {
        Objects.requireNonNull(key, "key");
        return replicationManager.replicateDelete(key);
    }

    public void removeFromNode(CacheNode node, String key) {
        replicationManager.removeFromNode(node, key);
    }

    public CacheNode getResponsibleNode(String key) {
        return ring.getPrimaryNode(key);
    }

    public List<CacheNode> getReplicaNodes(String key) {
        return replicationManager.getReplicaNodes(key);
    }

    public boolean isStoredOnNode(String key, CacheNode node) {
        return replicationManager.isStoredOnNode(key, node);
    }

    public Optional<VersionedValue> getVersionOnNode(String key, CacheNode node) {
        return replicationManager.getVersionOnNode(key, node);
    }
}
