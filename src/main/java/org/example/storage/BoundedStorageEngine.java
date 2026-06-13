package org.example.storage;

import org.example.eviction.EvictionPolicy;
import org.example.eviction.EvictionPolicyType;
import org.example.eviction.LFUEvictionPolicy;
import org.example.eviction.LRUEvictionPolicy;
import org.example.model.CacheEntry;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

public class BoundedStorageEngine implements StorageEngine {

    private final ConcurrentHashMap<String, CacheEntry> store = new ConcurrentHashMap<>();
    private final EvictionPolicy evictionPolicy;
    private final int maxCapacity;

    public BoundedStorageEngine(int maxCapacity, EvictionPolicyType policyType) {
        if (maxCapacity <= 0) {
            throw new IllegalArgumentException("maxCapacity must be positive");
        }
        this.maxCapacity = maxCapacity;
        this.evictionPolicy = createPolicy(policyType);
    }

    public BoundedStorageEngine(int maxCapacity, EvictionPolicy evictionPolicy) {
        if (maxCapacity <= 0) {
            throw new IllegalArgumentException("maxCapacity must be positive");
        }
        this.maxCapacity = maxCapacity;
        this.evictionPolicy = Objects.requireNonNull(evictionPolicy, "evictionPolicy");
    }

    @Override
    public void put(String key, CacheEntry value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");

        if (!store.containsKey(key)) {
            evictUntilCapacityAvailable();
        }

        boolean isUpdate = store.containsKey(key);
        store.put(key, value);

        if (isUpdate) {
            evictionPolicy.keyAccessed(key);
        } else {
            evictionPolicy.keyInserted(key);
        }
    }

    @Override
    public CacheEntry get(String key) {
        CacheEntry entry = store.get(key);
        if (entry != null) {
            evictionPolicy.keyAccessed(key);
        }
        return entry;
    }

    @Override
    public void delete(String key) {
        if (store.remove(key) != null) {
            evictionPolicy.keyRemoved(key);
        }
    }

    @Override
    public int getSize() {
        return store.size();
    }

    public int getMaxCapacity() {
        return maxCapacity;
    }

    private void evictUntilCapacityAvailable() {
        while (store.size() >= maxCapacity) {
            String victim = evictionPolicy.evict();
            if (victim == null) {
                return;
            }
            store.remove(victim);
            evictionPolicy.keyRemoved(victim);
        }
    }

    private EvictionPolicy createPolicy(EvictionPolicyType policyType) {
        return switch (policyType) {
            case LRU -> new LRUEvictionPolicy();
            case LFU -> new LFUEvictionPolicy();
        };
    }
}
