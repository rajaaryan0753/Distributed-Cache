package org.example.eviction;

public interface EvictionPolicy {

    void keyAccessed(String key);

    void keyInserted(String key);

    void keyRemoved(String key);

    String evict();
}