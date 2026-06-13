package org.example.model;

import java.util.Objects;

public class VersionedValue {

    private final String value;
    private final VectorClock vectorClock;

    public VersionedValue(String value, VectorClock vectorClock) {
        this.value = Objects.requireNonNull(value, "value");
        this.vectorClock = Objects.requireNonNull(vectorClock, "vectorClock");
    }

    public String getValue() {
        return value;
    }

    public VectorClock getVectorClock() {
        return vectorClock;
    }

    @Override
    public String toString() {
        return value + " " + vectorClock;
    }
}
