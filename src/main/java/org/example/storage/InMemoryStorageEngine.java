package org.example.storage;

import org.example.model.CacheEntry;

import java.util.concurrent.ConcurrentHashMap;

public class InMemoryStorageEngine implements StorageEngine{

    ConcurrentHashMap<String,CacheEntry> concurrentHashMap = new ConcurrentHashMap<>();

    @Override
    public void put(String key, CacheEntry value) {
        concurrentHashMap.put(key,value);
        return;
    }

    @Override
    public CacheEntry get(String key) {
        return concurrentHashMap.get(key);
    }

    @Override
    public void delete(String key) {
      concurrentHashMap.remove(key);
      return;
    }

    @Override
    public int getSize() {
        return concurrentHashMap.size();
    }
}
