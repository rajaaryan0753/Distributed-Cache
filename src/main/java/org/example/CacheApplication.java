package org.example;

import com.sun.net.httpserver.HttpServer;
import org.example.controller.CacheController;
import org.example.eviction.EvictionPolicyType;
import org.example.hashing.ConsistentHashRing;
import org.example.model.CacheNode;
import org.example.replication.ReplicationConfig;
import org.example.service.CacheService;
import org.example.storage.BoundedStorageEngine;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.Executors;

public class CacheApplication {

    private static final int DEFAULT_PORT = 8080;
    private static final int DEFAULT_CAPACITY = 100;
    private static final int DEFAULT_NODE_COUNT = 3;

    public static void main(String[] args) throws IOException {
        int port = DEFAULT_PORT;
        int capacity = DEFAULT_CAPACITY;
        int nodeCount = DEFAULT_NODE_COUNT;
        EvictionPolicyType evictionPolicy = EvictionPolicyType.LRU;

        if (args.length > 0) {
            port = Integer.parseInt(args[0]);
        }
        if (args.length > 1) {
            capacity = Integer.parseInt(args[1]);
        }
        if (args.length > 2) {
            evictionPolicy = EvictionPolicyType.valueOf(args[2].toUpperCase());
        }
        if (args.length > 3) {
            nodeCount = Integer.parseInt(args[3]);
        }

        CacheService cacheService = bootstrapCluster(capacity, evictionPolicy, nodeCount);
        startServer(port, cacheService, capacity, nodeCount);
    }

    private static CacheService bootstrapCluster(int capacity,
                                                 EvictionPolicyType evictionPolicy,
                                                 int nodeCount) {
        ConsistentHashRing ring = new ConsistentHashRing();
        CacheService cacheService = new CacheService(ring, ReplicationConfig.DEFAULT);

        for (int i = 1; i <= nodeCount; i++) {
            CacheNode node = new CacheNode(
                    "node-" + i,
                    "127.0.0.1",
                    8000 + i,
                    new BoundedStorageEngine(capacity, evictionPolicy)
            );
            cacheService.registerNode(node);
        }

        return cacheService;
    }

    private static void startServer(int port, CacheService cacheService, int capacity, int nodeCount)
            throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        CacheController controller = new CacheController(cacheService, capacity, nodeCount);
        server.createContext("/", controller);
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.start();

        System.out.println("Distributed cache API running on http://localhost:" + port);
        System.out.println("Endpoints:");
        System.out.println("  GET    /api/health");
        System.out.println("  GET    /api/cache/{key}");
        System.out.println("  PUT    /api/cache/{key}  body: {\"value\":\"...\",\"ttlMillis\":1000}");
        System.out.println("  DELETE /api/cache/{key}");
    }
}
