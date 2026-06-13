package org.example.model;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

public class VectorClock {

    private final Map<String, Integer> entries;

    public VectorClock() {
        this.entries = new HashMap<>();
    }

    private VectorClock(Map<String, Integer> entries) {
        this.entries = Collections.unmodifiableMap(new HashMap<>(entries));
    }

    public VectorClock increment(String nodeId) {
        Objects.requireNonNull(nodeId, "nodeId");
        Map<String, Integer> updated = new HashMap<>(entries);
        updated.merge(nodeId, 1, Integer::sum);
        return new VectorClock(updated);
    }

    public VectorClock merge(VectorClock other) {
        Objects.requireNonNull(other, "other");
        Map<String, Integer> merged = new HashMap<>(entries);
        for (Map.Entry<String, Integer> entry : other.entries.entrySet()) {
            merged.merge(entry.getKey(), entry.getValue(), Math::max);
        }
        return new VectorClock(merged);
    }

    public ClockRelation compare(VectorClock other) {
        Objects.requireNonNull(other, "other");

        boolean thisGreater = false;
        boolean otherGreater = false;

        for (String nodeId : unionKeys(other)) {
            int thisCount = entries.getOrDefault(nodeId, 0);
            int otherCount = other.entries.getOrDefault(nodeId, 0);

            if (thisCount > otherCount) {
                thisGreater = true;
            } else if (otherCount > thisCount) {
                otherGreater = true;
            }
        }

        if (thisGreater && otherGreater) {
            return ClockRelation.CONCURRENT;
        }
        if (thisGreater) {
            return ClockRelation.AFTER;
        }
        if (otherGreater) {
            return ClockRelation.BEFORE;
        }
        return ClockRelation.EQUAL;
    }

    public boolean dominates(VectorClock other) {
        return compare(other) == ClockRelation.AFTER || compare(other) == ClockRelation.EQUAL;
    }

    public boolean isConcurrentWith(VectorClock other) {
        return compare(other) == ClockRelation.CONCURRENT;
    }

    public Map<String, Integer> getEntries() {
        return entries;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        VectorClock that = (VectorClock) o;
        return Objects.equals(entries, that.entries);
    }

    @Override
    public int hashCode() {
        return Objects.hash(entries);
    }

    @Override
    public String toString() {
        return entries.toString();
    }

    private Iterable<String> unionKeys(VectorClock other) {
        Map<String, Boolean> keys = new HashMap<>();
        entries.keySet().forEach(key -> keys.put(key, true));
        other.entries.keySet().forEach(key -> keys.put(key, true));
        return keys.keySet();
    }
}
