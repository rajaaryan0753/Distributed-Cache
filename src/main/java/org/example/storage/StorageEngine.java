package org.example.storage;

import org.example.model.CacheEntry;

public interface StorageEngine {
    void put(String key, CacheEntry value);

    CacheEntry get(String key);

    void delete(String key);
    int getSize();
}
