package org.example.dto;

import org.example.model.VersionedValue;

import java.util.Map;

public class VersionResponse {

    private final String value;
    private final Map<String, Integer> vectorClock;

    public VersionResponse(String value, Map<String, Integer> vectorClock) {
        this.value = value;
        this.vectorClock = vectorClock;
    }

    public static VersionResponse fromVersionedValue(VersionedValue versionedValue) {
        return new VersionResponse(
                versionedValue.getValue(),
                versionedValue.getVectorClock().getEntries()
        );
    }

    public String getValue() {
        return value;
    }

    public Map<String, Integer> getVectorClock() {
        return vectorClock;
    }
}
