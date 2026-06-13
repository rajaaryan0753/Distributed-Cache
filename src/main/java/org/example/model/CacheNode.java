package org.example.model;

import org.example.storage.InMemoryStorageEngine;
import org.example.storage.StorageEngine;

import java.util.Objects;

public class CacheNode {

    private final String id;
    private final String host;
    private final int port;
    private final StorageEngine storageEngine;

    public CacheNode(String id, String host, int port) {
        this(id, host, port, new InMemoryStorageEngine());
    }

    public CacheNode(String id, String host, int port, StorageEngine storageEngine) {
        this.id = Objects.requireNonNull(id, "id");
        this.host = Objects.requireNonNull(host, "host");
        this.port = port;
        this.storageEngine = Objects.requireNonNull(storageEngine, "storageEngine");
    }

    public String getId() {
        return id;
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    public StorageEngine getStorageEngine() {
        return storageEngine;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        CacheNode cacheNode = (CacheNode) o;
        return Objects.equals(id, cacheNode.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

    @Override
    public String toString() {
        return "CacheNode{id='" + id + "', host='" + host + "', port=" + port + "}";
    }
}
