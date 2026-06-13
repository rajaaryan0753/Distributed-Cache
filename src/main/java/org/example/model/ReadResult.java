package org.example.model;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

public class ReadResult {

    public enum Status {
        FOUND,
        NOT_FOUND,
        CONFLICT
    }

    private final Status status;
    private final VersionedValue value;
    private final List<VersionedValue> siblings;

    private ReadResult(Status status, VersionedValue value, List<VersionedValue> siblings) {
        this.status = status;
        this.value = value;
        this.siblings = siblings;
    }

    public static ReadResult found(VersionedValue value) {
        return new ReadResult(Status.FOUND, Objects.requireNonNull(value), List.of());
    }

    public static ReadResult notFound() {
        return new ReadResult(Status.NOT_FOUND, null, List.of());
    }

    public static ReadResult conflict(List<VersionedValue> siblings) {
        if (siblings.size() < 2) {
            throw new IllegalArgumentException("conflict requires at least two sibling versions");
        }
        return new ReadResult(Status.CONFLICT, null, List.copyOf(siblings));
    }

    public Status getStatus() {
        return status;
    }

    public VersionedValue getValue() {
        return value;
    }

    public List<VersionedValue> getSiblings() {
        return siblings;
    }
}
