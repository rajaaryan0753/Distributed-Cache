package org.example.replication;

import org.example.model.CacheNode;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

public class NodeAvailabilityTracker {

    private final Set<String> unavailableNodeIds = new HashSet<>();

    public void markUnavailable(CacheNode node) {
        unavailableNodeIds.add(node.getId());
    }

    public void markAvailable(CacheNode node) {
        unavailableNodeIds.remove(node.getId());
    }

    public boolean isAvailable(CacheNode node) {
        Objects.requireNonNull(node, "node");
        return !unavailableNodeIds.contains(node.getId());
    }

    public boolean isUnavailable(CacheNode node) {
        return !isAvailable(node);
    }
}
