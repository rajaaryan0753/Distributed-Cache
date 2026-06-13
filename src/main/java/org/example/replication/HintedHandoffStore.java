package org.example.replication;

import org.example.model.CacheEntry;
import org.example.model.CacheNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class HintedHandoffStore {

    private final Map<String, List<HintedEntry>> hintsByHintNode = new HashMap<>();

    public void addHint(CacheNode hintNode, String targetNodeId, String key, CacheEntry entry) {
        Objects.requireNonNull(hintNode, "hintNode");
        hintsByHintNode.computeIfAbsent(hintNode.getId(), ignored -> new ArrayList<>())
                .add(new HintedEntry(targetNodeId, key, entry));
    }

    public List<HintedEntry> drainHintsForTarget(String targetNodeId) {
        List<HintedEntry> replayed = new ArrayList<>();

        for (List<HintedEntry> hints : hintsByHintNode.values()) {
            Iterator<HintedEntry> iterator = hints.iterator();
            while (iterator.hasNext()) {
                HintedEntry hint = iterator.next();
                if (hint.getTargetNodeId().equals(targetNodeId)) {
                    replayed.add(hint);
                    iterator.remove();
                }
            }
        }

        return replayed;
    }

    public boolean hasHintsForTarget(String targetNodeId) {
        for (List<HintedEntry> hints : hintsByHintNode.values()) {
            for (HintedEntry hint : hints) {
                if (hint.getTargetNodeId().equals(targetNodeId)) {
                    return true;
                }
            }
        }
        return false;
    }

    public int getHintCountForTarget(String targetNodeId) {
        int count = 0;
        for (List<HintedEntry> hints : hintsByHintNode.values()) {
            for (HintedEntry hint : hints) {
                if (hint.getTargetNodeId().equals(targetNodeId)) {
                    count++;
                }
            }
        }
        return count;
    }
}
