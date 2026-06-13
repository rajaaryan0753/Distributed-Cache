package org.example.replication;

public class ReplicationConfig {

    public static final ReplicationConfig DEFAULT = new ReplicationConfig(3, 2, 2);

    private final int replicaCount;
    private final int readQuorum;
    private final int writeQuorum;

    public ReplicationConfig(int replicaCount, int readQuorum, int writeQuorum) {
        if (replicaCount <= 0 || readQuorum <= 0 || writeQuorum <= 0) {
            throw new IllegalArgumentException("N, R, and W must all be positive");
        }
        if (readQuorum > replicaCount || writeQuorum > replicaCount) {
            throw new IllegalArgumentException("R and W cannot exceed N");
        }
        if (readQuorum + writeQuorum <= replicaCount) {
            throw new IllegalArgumentException("R + W must be greater than N");
        }

        this.replicaCount = replicaCount;
        this.readQuorum = readQuorum;
        this.writeQuorum = writeQuorum;
    }

    public int getReplicaCount() {
        return replicaCount;
    }

    public int getReadQuorum() {
        return readQuorum;
    }

    public int getWriteQuorum() {
        return writeQuorum;
    }
}
