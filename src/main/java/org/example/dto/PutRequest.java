package org.example.dto;

public class PutRequest {

    private String value;
    private Long ttlMillis;

    public String getValue() {
        return value;
    }

    public Long getTtlMillis() {
        return ttlMillis;
    }
}
