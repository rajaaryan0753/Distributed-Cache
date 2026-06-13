# Distributed Cache

A Java implementation of a distributed, highly available key-value cache inspired by the [Amazon Dynamo paper](https://www.allthingsdistributed.com/files/amazon-dynamo-sosp2007.pdf) (SOSP 2007). The project demonstrates core Dynamo concepts — consistent hashing, quorum replication, vector clocks, hinted handoff, and read repair — in a single-process, multi-node simulation with a REST API and per-node eviction policies.

---

## Table of Contents

- [Overview](#overview)
- [Features](#features)
- [Architecture](#architecture)
- [Tech Stack](#tech-stack)
- [Project Structure](#project-structure)
- [Getting Started](#getting-started)
- [REST API](#rest-api)
- [Configuration](#configuration)
- [Dynamo Concepts Implemented](#dynamo-concepts-implemented)
- [Console Demos](#console-demos)
- [Design Documents](#design-documents)
- [Limitations](#limitations)
- [Future Work](#future-work)

---

## Overview

This project models a cluster of cache nodes that cooperate to store and retrieve key-value pairs. A client (REST API or programmatic `CacheService`) interacts with a logical cluster; internally, keys are partitioned across nodes using a consistent hash ring, replicated to **N** successors, and read/written using **R/W quorum** rules.

Unlike a simple in-memory `HashMap`, this system is designed to:

- Survive temporary node failures via **hinted handoff**
- Detect and surface conflicting writes via **vector clocks**
- Heal stale replicas automatically via **read repair**
- Bound per-node memory via **LRU/LFU eviction**

> **Note:** All nodes currently run in a single JVM (in-process simulation). There is no real network RPC between nodes yet — each `CacheNode` owns a local `StorageEngine`. This keeps the focus on Dynamo's algorithms rather than transport plumbing.

---

## Features

| Phase | Feature | Description |
|-------|---------|-------------|
| 1 | **Consistent Hashing** | MD5-based ring with 150 virtual nodes per physical node |
| 1 | **Key Routing** | `CacheService` routes operations to the primary owner |
| 2 | **Replication** | Each key replicated to N=3 nodes on the ring |
| 2 | **Quorum Reads/Writes** | R=2, W=2 with constraint R + W > N |
| 3 | **Vector Clocks** | Per-write version tracking for conflict detection |
| 3 | **Sibling Detection** | Concurrent versions returned as `CONFLICT` |
| 4 | **Hinted Handoff** | Writes to unavailable replicas stored on hint nodes |
| 4 | **Read Repair** | Stale replicas updated on successful reads |
| 5 | **REST API** | JSON HTTP endpoints via JDK `HttpServer` |
| 5 | **Eviction** | Per-node LRU or LFU with configurable capacity |

---

## Architecture

![Distributed Cache Architecture](docs/architecture-diagram.png)

```
┌─────────────┐     HTTP/JSON      ┌──────────────────┐
│   Client    │ ─────────────────► │ CacheController  │
└─────────────┘                    └────────┬─────────┘
                                            │
                                            ▼
                                   ┌──────────────────┐
                                   │   CacheService   │  ← Facade / coordinator
                                   └────────┬─────────┘
                                            │
                         ┌──────────────────┼──────────────────┐
                         ▼                  ▼                  ▼
              ┌──────────────────┐ ┌──────────────┐ ┌─────────────────────┐
              │ ConsistentHashRing│ │ Replication │ │  CacheNode × N      │
              │  (partitioning)  │ │   Manager   │ │  (BoundedStorage)   │
              └──────────────────┘ └──────────────┘ └─────────────────────┘
```

### Request flow (write)

1. Client sends `PUT /api/cache/{key}`
2. `CacheController` delegates to `CacheService.put()`
3. Primary node (coordinator) is resolved via `ConsistentHashRing.getPrimaryNode(key)`
4. Coordinator increments vector clock and builds a `CacheEntry`
5. `ReplicationManager` writes to all N preference-list nodes (or hint nodes if unavailable)
6. Write succeeds if ≥ W replicas acknowledge

### Request flow (read)

1. Client sends `GET /api/cache/{key}`
2. `ReplicationManager` collects versions from available replicas
3. Dominated (stale) versions are pruned via vector clock comparison
4. If one winner → **read repair** pushes it to stale replicas → return `FOUND`
5. If multiple concurrent siblings → return `CONFLICT` (HTTP 409)

For full class-level design, sequence diagrams, and data models, see the **[docs/](./docs/)** folder.

---

## Tech Stack

| Component | Choice |
|-----------|--------|
| Language | Java 17 |
| Build | Maven |
| HTTP Server | JDK `com.sun.net.httpserver.HttpServer` |
| JSON | Gson 2.11.0 |
| Concurrency | `ConcurrentHashMap`, synchronized eviction policies |
| Hashing | MD5 (first 8 bytes → 64-bit ring position) |

---

## Project Structure

```
Distributed-Cache/
├── README.md
├── docs/
│   ├── README.md                  # Documentation index
│   ├── HLD.md                     # High-Level Design
│   ├── LLD.md                     # Low-Level Design
│   └── architecture-diagram.png
├── pom.xml
└── src/main/java/org/example/
    ├── CacheApplication.java      # REST server entry point
    ├── Main.java                  # Console demos for all phases
    │
    ├── controller/
    │   └── CacheController.java   # HTTP routing + JSON serialization
    │
    ├── dto/
    │   ├── CacheResponse.java
    │   ├── HealthResponse.java
    │   ├── PutRequest.java
    │   └── VersionResponse.java
    │
    ├── eviction/
    │   ├── EvictionPolicy.java
    │   ├── EvictionPolicyType.java
    │   ├── LRUEvictionPolicy.java
    │   └── LFUEvictionPolicy.java
    │
    ├── hashing/
    │   └── ConsistentHashRing.java
    │
    ├── model/
    │   ├── CacheEntry.java
    │   ├── CacheNode.java
    │   ├── ClockRelation.java
    │   ├── ReadResult.java
    │   ├── VectorClock.java
    │   └── VersionedValue.java
    │
    ├── replication/
    │   ├── HintedEntry.java
    │   ├── HintedHandoffStore.java
    │   ├── NodeAvailabilityTracker.java
    │   ├── QuorumException.java
    │   ├── ReplicationConfig.java
    │   └── ReplicationManager.java
    │
    ├── service/
    │   └── CacheService.java
    │
    └── storage/
        ├── StorageEngine.java
        ├── InMemoryStorageEngine.java
        └── BoundedStorageEngine.java
```

---

## Getting Started

### Prerequisites

- Java 17+
- Maven 3.6+

### Build

```bash
git clone <repo-url>
cd Distributed-Cache
mvn compile
```

### Start the REST API server

```bash
mvn compile exec:java
```

Default: `http://localhost:8080` with 3 nodes, capacity 100 keys/node, LRU eviction.

**Custom startup arguments:**

```bash
mvn compile exec:java -Dexec.args="8080 50 LFU 4"
#                        port  capacity  policy  nodeCount
```

| Argument | Default | Description |
|----------|---------|-------------|
| `port` | `8080` | HTTP listen port |
| `capacity` | `100` | Max keys per node |
| `policy` | `LRU` | Eviction policy (`LRU` or `LFU`) |
| `nodeCount` | `3` | Number of cache nodes |

### Run console demos

```bash
mvn -q -DskipTests package
java -cp target/classes:$(mvn -q dependency:build-classpath -Dmdep.outputFile=/dev/stdout) org.example.Main
```

Demos included:
- Phase 4: Hinted handoff
- Phase 4: Read repair
- Phase 5: LRU eviction
- Phase 3: Vector clock conflict detection

---

## REST API

Base URL: `http://localhost:8080`

### Health check

```http
GET /api/health
```

**Response (200):**
```json
{
  "status": "ok",
  "nodeCount": 3,
  "capacityPerNode": 100
}
```

---

### Put a key

```http
PUT /api/cache/{key}
Content-Type: application/json

{
  "value": "alice",
  "ttlMillis": 60000
}
```

| Field | Required | Description |
|-------|----------|-------------|
| `value` | Yes | String value to store |
| `ttlMillis` | No | Time-to-live in milliseconds. Omit for no expiry. |

**Response (201):**
```json
{
  "status": "STORED",
  "ownerNodeId": "node-2",
  "siblings": []
}
```

**Example:**
```bash
curl -X PUT http://localhost:8080/api/cache/user:42 \
  -H 'Content-Type: application/json' \
  -d '{"value":"alice","ttlMillis":60000}'
```

---

### Get a key

```http
GET /api/cache/{key}
```

**Response — found (200):**
```json
{
  "status": "FOUND",
  "value": "alice",
  "vectorClock": { "node-2": 1 },
  "siblings": []
}
```

**Response — not found (404):**
```json
{
  "status": "NOT_FOUND",
  "siblings": []
}
```

**Response — conflict (409):**
```json
{
  "status": "CONFLICT",
  "siblings": [
    { "value": "item-A", "vectorClock": { "node-a": 1 } },
    { "value": "item-B", "vectorClock": { "node-b": 1 } }
  ]
}
```

**Example:**
```bash
curl http://localhost:8080/api/cache/user:42
```

---

### Delete a key

```http
DELETE /api/cache/{key}
```

**Response (200):**
```json
{ "status": "DELETED", "siblings": [] }
```

**Response (404):** key not found.

**Example:**
```bash
curl -X DELETE http://localhost:8080/api/cache/user:42
```

---

### HTTP status codes

| Code | Meaning |
|------|---------|
| `200` | Successful read or delete |
| `201` | Key stored |
| `400` | Bad request (missing body/value) |
| `404` | Key or route not found |
| `405` | Method not allowed |
| `409` | Conflicting sibling versions detected |
| `500` | Internal server error |

---

## Configuration

### Replication (quorum)

Default: `ReplicationConfig(3, 2, 2)` — N=3, R=2, W=2.

```java
ReplicationConfig config = new ReplicationConfig(
    3,  // N: replica count
    2,  // R: read quorum
    2   // W: write quorum
);
// Constraint: R + W > N
```

### Consistent hashing

Default: 150 virtual nodes per physical node.

```java
ConsistentHashRing ring = new ConsistentHashRing(150);
```

### Eviction

```java
new BoundedStorageEngine(100, EvictionPolicyType.LRU);
new BoundedStorageEngine(100, EvictionPolicyType.LFU);
```

---

## Dynamo Concepts Implemented

### 1. Consistent Hashing + Virtual Nodes

Keys and nodes are mapped onto a 64-bit ring using MD5. Each physical node contributes 150 virtual nodes (`nodeId#0` … `nodeId#149`) for better load distribution. The primary owner of a key is the first node at or clockwise from `hash(key)`.

### 2. Replication & Quorum

The N successor nodes on the ring form the **preference list** for a key. Writes must succeed on W nodes; reads consult R nodes. With N=3, R=2, W=2, the system tolerates one unavailable replica while maintaining consistency guarantees (R + W > N).

### 3. Vector Clocks

Each write increments the coordinator's entry in the vector clock (e.g. `{node-a=1}` → `{node-a=2}`). On read, clocks are compared:

| Relation | Meaning |
|----------|---------|
| `AFTER` | Strict descendant — newer version |
| `BEFORE` | Strict ancestor — older version |
| `EQUAL` | Same version |
| `CONCURRENT` | Sibling — conflict, neither dominates |

### 4. Hinted Handoff (Sloppy Quorum)

When a preference-list node is temporarily unavailable, the write is stored on the next available node **outside** the preference list, tagged with a hint: "this data belongs to node-X." When node-X recovers, hints are replayed.

### 5. Read Repair

On a successful read with a single winning version, any replica holding a stale or missing copy is updated in the background before the response is returned.

---

## Console Demos

`Main.java` runs four isolated demonstrations:

```
=== Phase 4: Hinted handoff ===
Marking node-a temporarily unavailable
Pending hints for failed replica: true
Replayed hints after recovery: bob {node-a=1}

=== Phase 4: Read repair ===
Stale replica before read: false
Stale replica after read:  true

=== Phase 5: LRU eviction (capacity=2) ===
Keys after inserting a, b, touching a, then inserting c: a c

=== Phase 3: Vector clocks (conflict detection) ===
Read status: CONFLICT
Sibling versions: item-B {node-b=1} | item-A {node-a=1}
```

---

## Design Documents

All design documentation lives in the **[docs/](./docs/)** folder:

| Document | Description |
|----------|-------------|
| [docs/README.md](./docs/README.md) | Documentation index |
| [docs/HLD.md](./docs/HLD.md) | **High-Level Design** — goals, CAP tradeoffs, deployment, component boundaries |
| [docs/LLD.md](./docs/LLD.md) | **Low-Level Design** — classes, algorithms, sequence diagrams, data models |
| [docs/architecture-diagram.png](./docs/architecture-diagram.png) | One-page architecture diagram |

**Recommended reading order:** README → HLD → LLD

| External Reference | Link |
|--------------------|------|
| Dynamo Paper | [SOSP 2007](https://www.allthingsdistributed.com/files/amazon-dynamo-sosp2007.pdf) |

---

## Limitations

This is an **educational implementation**, not production-ready infrastructure.

| Area | Current state |
|------|---------------|
| **Networking** | All nodes in one JVM; no real inter-node RPC |
| **Persistence** | In-memory only; data lost on restart |
| **Membership** | Static node list; no gossip protocol |
| **Anti-entropy** | No Merkle-tree background sync |
| **Security** | No authentication or TLS |
| **Conflict resolution** | Conflicts surfaced to client; no automatic merge |
| **Monitoring** | Health endpoint only; no metrics |

---

## Future Work

- [ ] Real network transport (HTTP/gRPC between nodes)
- [ ] Gossip-based membership and failure detection
- [ ] Merkle-tree anti-entropy synchronization
- [ ] JUnit test suite for ring, quorum, vector clocks
- [ ] Client-side conflict resolution (merge function)
- [ ] Persistent storage backend (RocksDB, etc.)
- [ ] Docker Compose multi-instance deployment

---

## License

Educational / portfolio project. See repository for license details.
