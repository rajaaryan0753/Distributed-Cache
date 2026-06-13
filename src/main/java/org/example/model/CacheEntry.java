package org.example.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class CacheEntry {

    private final String value;
    private final long expiryTime;
    private final VectorClock vectorClock;

    public CacheEntry(String value, long expiryTime) {
        this(value, expiryTime, new VectorClock());
    }

    public CacheEntry(String value, long expiryTime, VectorClock vectorClock) {
        this.value = Objects.requireNonNull(value, "value");
        this.expiryTime = expiryTime;
        this.vectorClock = Objects.requireNonNull(vectorClock, "vectorClock");
    }

    public String getValue() {
        return value;
    }

    public long getExpiryTime() {
        return expiryTime;
    }

    public VectorClock getVectorClock() {
        return vectorClock;
    }

    public boolean isExpired() {
        return expiryTime != Long.MAX_VALUE && System.currentTimeMillis() > expiryTime;
    }
}
