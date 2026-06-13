package org.example.eviction;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;

public class LFUEvictionPolicy implements EvictionPolicy {

    private final Map<String, Integer> frequencies = new HashMap<>();
    private final Map<Integer, LinkedHashSet<String>> keysByFrequency = new HashMap<>();
    private int minimumFrequency = 0;

    @Override
    public synchronized void keyAccessed(String key) {
        if (!frequencies.containsKey(key)) {
            keyInserted(key);
            return;
        }
        incrementFrequency(key);
    }

    @Override
    public synchronized void keyInserted(String key) {
        frequencies.put(key, 1);
        keysByFrequency.computeIfAbsent(1, ignored -> new LinkedHashSet<>()).add(key);
        minimumFrequency = 1;
    }

    @Override
    public synchronized void keyRemoved(String key) {
        Integer frequency = frequencies.remove(key);
        if (frequency == null) {
            return;
        }

        LinkedHashSet<String> bucket = keysByFrequency.get(frequency);
        if (bucket != null) {
            bucket.remove(key);
            if (bucket.isEmpty()) {
                keysByFrequency.remove(frequency);
            }
        }
    }

    @Override
    public synchronized String evict() {
        LinkedHashSet<String> bucket = keysByFrequency.get(minimumFrequency);
        if (bucket == null || bucket.isEmpty()) {
            return null;
        }

        String victim = bucket.iterator().next();
        keyRemoved(victim);
        return victim;
    }

    private void incrementFrequency(String key) {
        int currentFrequency = frequencies.get(key);
        LinkedHashSet<String> currentBucket = keysByFrequency.get(currentFrequency);
        if (currentBucket != null) {
            currentBucket.remove(key);
            if (currentBucket.isEmpty()) {
                keysByFrequency.remove(currentFrequency);
            }
        }

        int nextFrequency = currentFrequency + 1;
        frequencies.put(key, nextFrequency);
        keysByFrequency.computeIfAbsent(nextFrequency, ignored -> new LinkedHashSet<>()).add(key);
        minimumFrequency = Math.max(minimumFrequency, 1);
    }
}
