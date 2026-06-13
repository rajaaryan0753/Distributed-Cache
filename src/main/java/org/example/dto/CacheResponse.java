package org.example.dto;

import org.example.model.ReadResult;

import java.util.List;
import java.util.Map;

public class CacheResponse {

    private final String status;
    private final String value;
    private final Map<String, Integer> vectorClock;
    private final List<VersionResponse> siblings;
    private final String ownerNodeId;

    private CacheResponse(String status,
                          String value,
                          Map<String, Integer> vectorClock,
                          List<VersionResponse> siblings,
                          String ownerNodeId) {
        this.status = status;
        this.value = value;
        this.vectorClock = vectorClock;
        this.siblings = siblings;
        this.ownerNodeId = ownerNodeId;
    }

    public static CacheResponse fromReadResult(ReadResult result) {
        return switch (result.getStatus()) {
            case FOUND -> new CacheResponse(
                    "FOUND",
                    result.getValue().getValue(),
                    result.getValue().getVectorClock().getEntries(),
                    List.of(),
                    null
            );
            case NOT_FOUND -> new CacheResponse("NOT_FOUND", null, null, List.of(), null);
            case CONFLICT -> new CacheResponse(
                    "CONFLICT",
                    null,
                    null,
                    result.getSiblings().stream()
                            .map(VersionResponse::fromVersionedValue)
                            .toList(),
                    null
            );
        };
    }

    public static CacheResponse putSuccess(String ownerNodeId) {
        return new CacheResponse("STORED", null, null, List.of(), ownerNodeId);
    }

    public static CacheResponse deleted() {
        return new CacheResponse("DELETED", null, null, List.of(), null);
    }

    public static CacheResponse notFound() {
        return new CacheResponse("NOT_FOUND", null, null, List.of(), null);
    }

    public static CacheResponse error(String message) {
        return new CacheResponse("ERROR", message, null, List.of(), null);
    }

    public String getStatus() {
        return status;
    }

    public String getValue() {
        return value;
    }

    public Map<String, Integer> getVectorClock() {
        return vectorClock;
    }

    public List<VersionResponse> getSiblings() {
        return siblings;
    }

    public String getOwnerNodeId() {
        return ownerNodeId;
    }
}
