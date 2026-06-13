package org.example.controller;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import org.example.dto.CacheResponse;
import org.example.dto.HealthResponse;
import org.example.dto.PutRequest;
import org.example.model.ReadResult;
import org.example.service.CacheService;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

public class CacheController implements HttpHandler {

    private static final String CACHE_PREFIX = "/api/cache/";
    private static final String HEALTH_PATH = "/api/health";

    private final CacheService cacheService;
    private final int capacityPerNode;
    private final int nodeCount;
    private final Gson gson = new GsonBuilder().create();

    public CacheController(CacheService cacheService, int capacityPerNode, int nodeCount) {
        this.cacheService = cacheService;
        this.capacityPerNode = capacityPerNode;
        this.nodeCount = nodeCount;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();

            if (HEALTH_PATH.equals(path) && "GET".equals(method)) {
                handleHealth(exchange);
                return;
            }

            if (path.startsWith(CACHE_PREFIX)) {
                String key = URLDecoder.decode(path.substring(CACHE_PREFIX.length()), StandardCharsets.UTF_8);
                routeCacheRequest(exchange, method, key);
                return;
            }

            send(exchange, 404, CacheResponse.error("Route not found"));
        } catch (IllegalArgumentException ex) {
            send(exchange, 400, CacheResponse.error(ex.getMessage()));
        } catch (Exception ex) {
            send(exchange, 500, CacheResponse.error(ex.getMessage()));
        }
    }

    private void routeCacheRequest(HttpExchange exchange, String method, String key) throws IOException {
        switch (method) {
            case "GET" -> handleGet(exchange, key);
            case "PUT" -> handlePut(exchange, key);
            case "DELETE" -> handleDelete(exchange, key);
            default -> send(exchange, 405, CacheResponse.error("Method not allowed"));
        }
    }

    private void handleHealth(HttpExchange exchange) throws IOException {
        HealthResponse response = new HealthResponse("ok", nodeCount, capacityPerNode);
        send(exchange, 200, response);
    }

    private void handleGet(HttpExchange exchange, String key) throws IOException {
        ReadResult result = cacheService.read(key);
        CacheResponse response = CacheResponse.fromReadResult(result);

        int statusCode = switch (result.getStatus()) {
            case FOUND -> 200;
            case NOT_FOUND -> 404;
            case CONFLICT -> 409;
        };
        send(exchange, statusCode, response);
    }

    private void handlePut(HttpExchange exchange, String key) throws IOException {
        PutRequest request = parseBody(exchange, PutRequest.class);
        if (request.getValue() == null || request.getValue().isBlank()) {
            throw new IllegalArgumentException("value is required");
        }

        if (request.getTtlMillis() == null) {
            cacheService.put(key, request.getValue());
        } else {
            cacheService.put(key, request.getValue(), request.getTtlMillis());
        }

        CacheResponse response = CacheResponse.putSuccess(cacheService.getResponsibleNode(key).getId());
        send(exchange, 201, response);
    }

    private void handleDelete(HttpExchange exchange, String key) throws IOException {
        boolean deleted = cacheService.delete(key);
        if (deleted) {
            send(exchange, 200, CacheResponse.deleted());
        } else {
            send(exchange, 404, CacheResponse.notFound());
        }
    }

    private <T> T parseBody(HttpExchange exchange, Class<T> type) throws IOException {
        try (InputStream inputStream = exchange.getRequestBody()) {
            String body = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
            if (body.isBlank()) {
                throw new IllegalArgumentException("Request body is required");
            }
            return gson.fromJson(body, type);
        }
    }

    private void send(HttpExchange exchange, int statusCode, Object body) throws IOException {
        byte[] payload = gson.toJson(body).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(statusCode, payload.length);
        exchange.getResponseBody().write(payload);
        exchange.close();
    }
}
