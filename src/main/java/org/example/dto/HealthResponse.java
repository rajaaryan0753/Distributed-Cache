package org.example.dto;

public class HealthResponse {

    private final String status;
    private final int nodeCount;
    private final int capacityPerNode;

    public HealthResponse(String status, int nodeCount, int capacityPerNode) {
        this.status = status;
        this.nodeCount = nodeCount;
        this.capacityPerNode = capacityPerNode;
    }

    public String getStatus() {
        return status;
    }

    public int getNodeCount() {
        return nodeCount;
    }

    public int getCapacityPerNode() {
        return capacityPerNode;
    }
}
