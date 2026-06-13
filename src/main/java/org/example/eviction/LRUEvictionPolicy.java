package org.example.eviction;

import java.util.LinkedHashMap;
import java.util.Map;

public class LRUEvictionPolicy implements EvictionPolicy {

    private final LinkedHashMap<String, Boolean> accessOrder = new LinkedHashMap<>(16, 0.75f, true);

    @Override
    public synchronized void keyAccessed(String key) {
        touch(key);
    }

    @Override
    public synchronized void keyInserted(String key) {
        touch(key);
    }

    @Override
    public synchronized void keyRemoved(String key) {
        accessOrder.remove(key);
    }

    @Override
    public synchronized String evict() {
        if (accessOrder.isEmpty()) {
            return null;
        }
        Map.Entry<String, Boolean> eldest = accessOrder.entrySet().iterator().next();
        return eldest.getKey();
    }

    private void touch(String key) {
        accessOrder.put(key, Boolean.TRUE);
    }
}
