package org.example.replication;

import org.example.model.CacheEntry;

import java.util.Objects;

public class HintedEntry {

    private final String targetNodeId;
    private final String key;
    private final CacheEntry entry;

    public HintedEntry(String targetNodeId, String key, CacheEntry entry) {
        this.targetNodeId = Objects.requireNonNull(targetNodeId, "targetNodeId");
        this.key = Objects.requireNonNull(key, "key");
        this.entry = Objects.requireNonNull(entry, "entry");
    }

    public String getTargetNodeId() {
        return targetNodeId;
    }

    public String getKey() {
        return key;
    }

    public CacheEntry getEntry() {
        return entry;
    }
}
