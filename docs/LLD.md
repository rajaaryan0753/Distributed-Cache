# Low-Level Design (LLD) — Distributed Cache

This document describes the **internal design** of the Distributed Cache system: component responsibilities, data models, algorithms, and interaction flows. It is intended for developers who want to understand or extend the implementation.

For system-level goals, CAP tradeoffs, and deployment views, see **[HLD.md](./HLD.md)**.

**Reference:** [Amazon Dynamo (SOSP 2007)](https://www.allthingsdistributed.com/files/amazon-dynamo-sosp2007.pdf)

---

## Table of Contents

1. [System Context](#1-system-context)
2. [Layered Architecture](#2-layered-architecture)
3. [Component Design](#3-component-design)
4. [Data Models](#4-data-models)
5. [Core Algorithms](#5-core-algorithms)
6. [Sequence Diagrams](#6-sequence-diagrams)
7. [API Layer Design](#7-api-layer-design)
8. [Storage & Eviction Design](#8-storage--eviction-design)
9. [Failure Handling](#9-failure-handling)
10. [Concurrency Model](#10-concurrency-model)
11. [Configuration & Constants](#11-configuration--constants)
12. [Extension Points](#12-extension-points)

---

## 1. System Context

```mermaid
C4Context
    title System Context

    Person(client, "Client", "HTTP or programmatic caller")
    System(cache, "Distributed Cache", "Dynamo-inspired partitioned replicated KV cache")
    System_Ext(dynamo, "Dynamo Paper", "Architectural reference")

    Rel(client, cache, "PUT/GET/DELETE keys")
    Rel(cache, dynamo, "Implements core concepts")
```

### Actors

| Actor | Role |
|-------|------|
| **HTTP Client** | External caller via REST (`CacheController`) |
| **Programmatic Client** | In-process caller via `CacheService` |
| **Coordinator** | Primary ring node for a given key; drives clock increment on writes |
| **Replica Node** | Any of the N preference-list nodes holding a copy |
| **Hint Node** | Node outside preference list temporarily holding data for a down replica |

### Deployment model (current)

All `CacheNode` instances live in a **single JVM**. Each node has:
- A unique `id`, `host`, `port` (metadata only today)
- Its own `StorageEngine` instance (isolated keyspace)

There is no socket communication between nodes; routing is simulated by direct method calls on in-memory objects.

---

## 2. Layered Architecture

```
┌─────────────────────────────────────────────────────────────┐
│  Presentation Layer                                         │
│  CacheController  ·  CacheApplication  ·  Main (demos)      │
├─────────────────────────────────────────────────────────────┤
│  Service Layer                                              │
│  CacheService                                               │
├─────────────────────────────────────────────────────────────┤
│  Domain / Coordination Layer                                │
│  ReplicationManager  ·  ConsistentHashRing                  │
├─────────────────────────────────────────────────────────────┤
│  Infrastructure Layer                                       │
│  BoundedStorageEngine  ·  HintedHandoffStore                │
│  NodeAvailabilityTracker  ·  EvictionPolicy implementations │
├─────────────────────────────────────────────────────────────┤
│  Model Layer                                                │
│  CacheEntry  ·  CacheNode  ·  VectorClock  ·  ReadResult    │
└─────────────────────────────────────────────────────────────┘
```

### Dependency direction

```
CacheController → CacheService → ReplicationManager → ConsistentHashRing
                                              ↓
                                         CacheNode → StorageEngine → EvictionPolicy
```

No layer skips its immediate downstream dependency. `CacheService` is the single façade for all cache operations.

---

## 3. Component Design

### 3.1 Class Diagram (core)

```mermaid
classDiagram
    class CacheApplication {
        +main(args)
        -bootstrapCluster()
        -startServer()
    }

    class CacheController {
        -CacheService cacheService
        -Gson gson
        +handle(HttpExchange)
        -handleGet()
        -handlePut()
        -handleDelete()
        -handleHealth()
    }

    class CacheService {
        -ConsistentHashRing ring
        -ReplicationManager replicationManager
        +put(key, value)
        +read(key) ReadResult
        +delete(key)
        +registerNode(node)
        +markNodeUnavailable(node)
        +markNodeAvailable(node)
    }

    class ConsistentHashRing {
        -TreeMap~Long,CacheNode~ ring
        -int virtualNodesPerNode
        +addNode(node)
        +removeNode(node)
        +getPrimaryNode(key) CacheNode
        +getNodesForKey(key, count) List
        -hash(key) long
    }

    class ReplicationManager {
        -ConsistentHashRing ring
        -ReplicationConfig config
        -NodeAvailabilityTracker availability
        -HintedHandoffStore hintedHandoffStore
        +replicatePut(key, value, expiry, coordinator)
        +replicateGet(key) ReadResult
        +writeWithHintedHandoff()
        +readRepair()
        +pruneDominatedVersions()
    }

    class ReplicationConfig {
        -int replicaCount N
        -int readQuorum R
        -int writeQuorum W
    }

    class CacheNode {
        -String id
        -String host
        -int port
        -StorageEngine storageEngine
    }

    class StorageEngine {
        <<interface>>
        +put(key, entry)
        +get(key) CacheEntry
        +delete(key)
        +getSize() int
    }

    class BoundedStorageEngine {
        -ConcurrentHashMap store
        -EvictionPolicy evictionPolicy
        -int maxCapacity
    }

    class EvictionPolicy {
        <<interface>>
        +keyAccessed(key)
        +keyInserted(key)
        +keyRemoved(key)
        +evict() String
    }

    class CacheEntry {
        -String value
        -long expiryTime
        -VectorClock vectorClock
    }

    class VectorClock {
        -Map~String,Integer~ entries
        +increment(nodeId) VectorClock
        +compare(other) ClockRelation
    }

    CacheApplication --> CacheController
    CacheController --> CacheService
    CacheService --> ConsistentHashRing
    CacheService --> ReplicationManager
    ReplicationManager --> ConsistentHashRing
    ReplicationManager --> ReplicationConfig
    ReplicationManager --> HintedHandoffStore
    ReplicationManager --> NodeAvailabilityTracker
    CacheNode --> StorageEngine
    BoundedStorageEngine ..|> StorageEngine
    BoundedStorageEngine --> EvictionPolicy
    LRUEvictionPolicy ..|> EvictionPolicy
    LFUEvictionPolicy ..|> EvictionPolicy
    BoundedStorageEngine --> CacheEntry
```

---

### 3.2 Component Responsibilities

| Component | Package | Responsibility |
|-----------|---------|----------------|
| `CacheApplication` | `org.example` | Bootstrap cluster, start HTTP server |
| `CacheController` | `controller` | Parse HTTP, serialize JSON, map status codes |
| `CacheService` | `service` | Public API; resolves coordinator; delegates to `ReplicationManager` |
| `ConsistentHashRing` | `hashing` | Node registration, key→node mapping, preference list |
| `ReplicationManager` | `replication` | Quorum writes/reads, hints, read repair, version reconciliation |
| `ReplicationConfig` | `replication` | N/R/W parameters with validation |
| `HintedHandoffStore` | `replication` | In-memory hint queue per hint-node |
| `NodeAvailabilityTracker` | `replication` | Tracks temporarily unavailable node IDs |
| `CacheNode` | `model` | Node identity + storage engine reference |
| `BoundedStorageEngine` | `storage` | Capacity-limited KV store with eviction |
| `VectorClock` | `model` | Version causality tracking |
| `ReadResult` | `model` | Typed read outcome (FOUND/NOT_FOUND/CONFLICT) |

---

## 4. Data Models

### 4.1 CacheEntry

The atomic unit stored on each node.

```java
CacheEntry {
    String value;           // Payload
    long expiryTime;        // Epoch ms; Long.MAX_VALUE = no expiry
    VectorClock vectorClock; // Causality metadata
}
```

**Expiry check:**
```
isExpired() = expiryTime != MAX_VALUE AND now() > expiryTime
```

Expired entries are treated as misses and lazily deleted on read.

---

### 4.2 VectorClock

A map of `nodeId → counter`. Immutable updates via `increment()`.

```
Example progression:
  Write by node-a (new key):  {node-a: 1}
  Write by node-a (update):   {node-a: 2}
  Write by node-b (partition): {node-b: 1}   ← concurrent sibling
```

**Comparison algorithm (`compare(other)`):**

```
thisGreater  = ∃ node: this[node] > other[node]
otherGreater = ∃ node: other[node] > this[node]

if thisGreater AND otherGreater → CONCURRENT
if thisGreater only             → AFTER   (this is descendant)
if otherGreater only            → BEFORE
else                            → EQUAL
```

---

### 4.3 ReadResult

| Status | Fields populated | HTTP code |
|--------|------------------|-----------|
| `FOUND` | `value: VersionedValue` | 200 |
| `NOT_FOUND` | none | 404 |
| `CONFLICT` | `siblings: List<VersionedValue>` | 409 |

---

### 4.4 HintedEntry

```java
HintedEntry {
    String targetNodeId;  // Down replica that should eventually own this
    String key;
    CacheEntry entry;
}
```

Stored in `HintedHandoffStore` keyed by the **hint node's id** (the node physically holding the data).

---

### 4.5 Ring Structure

```
ConsistentHashRing {
    TreeMap<Long, CacheNode> ring   // token → physical node
    int virtualNodesPerNode = 150
}
```

Virtual node keys: `"node-a#0"`, `"node-a#1"`, … `"node-a#149"`, each MD5-hashed to a ring position.

---

## 5. Core Algorithms

### 5.1 Key Lookup (Primary Node)

```
INPUT:  key
OUTPUT: primary CacheNode

token = MD5(key)[0:8]
entry = ring.ceilingEntry(token)
if entry == null:
    entry = ring.firstEntry()   // wrap around
return entry.value
```

**Time complexity:** O(log V) where V = virtual node count.

---

### 5.2 Preference List (N Replicas)

```
INPUT:  key, count N
OUTPUT: List of N distinct physical nodes (clockwise from primary)

start = hash(key)
seen  = {}
result = []
cursor = start

while |result| < N and |seen| < physicalNodeCount:
    entry = ring.ceilingEntry(cursor)
    if entry == null: entry = ring.firstEntry()
    cursor = entry.key + 1
    if entry.node.id not in seen:
        seen.add(entry.node.id)
        result.add(entry.node)

return result
```

---

### 5.3 Write Path (`replicatePut`)

```
1. coordinator = ring.getPrimaryNode(key)
2. existing = coordinator.storage.get(key)
3. clock = existing?.clock ?? new VectorClock()
4. clock = clock.increment(coordinator.id)
5. entry = CacheEntry(value, expiry, clock)
6. writeWithHintedHandoff(key, entry)
```

**`writeWithHintedHandoff`:**

```
preferenceList = getReplicaNodes(key)         // N nodes
hintCandidates = nodes outside preferenceList // available only
successes = 0
hintIdx = 0

for replica in preferenceList:
    if availability.isAvailable(replica):
        replica.storage.put(key, entry)
        successes++
    else if hintIdx < len(hintCandidates):
        hintNode = hintCandidates[hintIdx++]
        hintedHandoffStore.addHint(hintNode, replica.id, key, entry)
        successes++    // sloppy quorum: hint counts as success

if successes < W:
    throw QuorumException
```

---

### 5.4 Read Path (`replicateGet`)

```
1. replicas = getReplicaNodes(key)
2. collected = []
   for node in replicas (available only):
       entry = node.storage.get(key)
       if entry != null and not expired:
           collected.add(entry)
       else if expired:
           node.storage.delete(key)

3. if collected.isEmpty(): return NOT_FOUND

4. siblings = pruneDominatedVersions(collected)

5. if |siblings| == 1:
       winner = siblings[0]
       readRepair(key, replicas, winner)
       return FOUND(winner)

6. return CONFLICT(siblings)
```

**`pruneDominatedVersions`:**

```
unique = dedupeByClock(versions)   // same clock+value from multiple replicas
survivors = []

for candidate in unique:
    dominated = false
    for other in unique:
        if other.clock.compare(candidate.clock) == AFTER:
            dominated = true
    if not dominated:
        survivors.add(candidate)

return survivors
```

---

### 5.5 Read Repair

```
for replica in preferenceList (available only):
    local = replica.storage.get(key)
    if local == null OR local.expired OR winner.clock > local.clock:
        replica.storage.put(key, winner)
```

Read repair only runs when a **single non-conflicting winner** exists. Conflicting siblings are never auto-merged.

---

### 5.6 Hint Replay (Node Recovery)

```
on markNodeAvailable(recoveredNode):
    availability.markAvailable(recoveredNode)
    hints = hintedHandoffStore.drainHintsForTarget(recoveredNode.id)
    for hint in hints:
        recoveredNode.storage.put(hint.key, hint.entry)
```

---

### 5.7 LRU Eviction

```
Data structures:
    LinkedHashMap<String, Boolean> accessOrder  (access-order=true)

keyAccessed(key) / keyInserted(key):
    accessOrder.put(key, TRUE)

evict():
    return accessOrder.eldestEntry().key   // least recently used

On eviction in BoundedStorageEngine:
    victim = policy.evict()
    store.remove(victim)
    policy.keyRemoved(victim)
```

---

### 5.8 LFU Eviction

```
Data structures:
    Map<String, Integer> frequencies
    Map<Integer, LinkedHashSet<String>> keysByFrequency
    int minimumFrequency

keyInserted(key):
    frequencies[key] = 1
    keysByFrequency[1].add(key)
    minimumFrequency = 1

keyAccessed(key):
    increment frequency bucket for key

evict():
    victim = keysByFrequency[minimumFrequency].first()
    remove victim from all structures
    return victim
```

Tie-breaking within the same frequency uses `LinkedHashSet` insertion order (least recently used among equal frequency).

---

## 6. Sequence Diagrams

### 6.1 PUT (all replicas healthy)

```mermaid
sequenceDiagram
    participant C as Client
    participant CC as CacheController
    participant CS as CacheService
    participant RM as ReplicationManager
    participant R as ConsistentHashRing
    participant N1 as Replica 1
    participant N2 as Replica 2
    participant N3 as Replica 3

    C->>CC: PUT /api/cache/user:1 {value:"alice"}
    CC->>CS: put("user:1", "alice")
    CS->>R: getPrimaryNode("user:1")
    R-->>CS: node-1 (coordinator)
    CS->>RM: replicatePut(key, value, expiry, coordinator)
    RM->>RM: increment vector clock on coordinator
    RM->>R: getNodesForKey("user:1", N=3)
    R-->>RM: [node-1, node-2, node-3]
    RM->>N1: storage.put(key, entry)
    RM->>N2: storage.put(key, entry)
    RM->>N3: storage.put(key, entry)
    RM-->>CS: success (W=2 met)
    CS-->>CC: ownerNodeId
    CC-->>C: 201 {status:"STORED"}
```

---

### 6.2 PUT with Hinted Handoff

```mermaid
sequenceDiagram
    participant CS as CacheService
    participant RM as ReplicationManager
    participant N1 as Replica 1 (DOWN)
    participant N2 as Replica 2
    participant N3 as Replica 3
    participant H as Hint Node (node-4)
    participant HS as HintedHandoffStore

    CS->>RM: replicatePut(key, entry)
    RM->>N1: unavailable — skip direct write
    RM->>HS: addHint(node-4, target=node-1, key, entry)
    RM->>N2: storage.put(key, entry)
    RM->>N3: storage.put(key, entry)
    Note over RM: successes=3 (hint counts) ≥ W=2
```

---

### 6.3 GET with Read Repair

```mermaid
sequenceDiagram
    participant C as Client
    participant RM as ReplicationManager
    participant N1 as Replica 1
    participant N2 as Replica 2 (stale)
    participant N3 as Replica 3

    C->>RM: replicateGet(key)
    RM->>N1: get(key) → entry v2
    RM->>N2: get(key) → null (stale)
    RM->>N3: get(key) → entry v2
    RM->>RM: pruneDominatedVersions → winner v2
    RM->>N2: readRepair → put(key, v2)
    RM-->>C: FOUND(v2)
```

---

### 6.4 GET with Conflict

```mermaid
sequenceDiagram
    participant C as Client
    participant RM as ReplicationManager
    participant NA as Node A
    participant NB as Node B

    Note over NA,NB: Partition caused concurrent writes
    RM->>NA: get(key) → {value:"item-A", clock:{node-a:1}}
    RM->>NB: get(key) → {value:"item-B", clock:{node-b:1}}
    RM->>RM: compare clocks → CONCURRENT (siblings)
    RM-->>C: CONFLICT([item-A, item-B])
    Note over C: Client must merge or choose
```

---

### 6.5 Node Recovery + Hint Replay

```mermaid
sequenceDiagram
    participant CS as CacheService
    participant RM as ReplicationManager
    participant AV as NodeAvailabilityTracker
    participant HS as HintedHandoffStore
    participant N1 as Recovered Node

    CS->>RM: markNodeAvailable(node-1)
    RM->>AV: markAvailable(node-1)
    RM->>HS: drainHintsForTarget("node-1")
    HS-->>RM: [HintedEntry(key, entry), ...]
    loop each hint
        RM->>N1: storage.put(key, entry)
    end
```

---

## 7. API Layer Design

### 7.1 CacheController routing

| Path pattern | Method | Handler |
|--------------|--------|---------|
| `/api/health` | GET | `handleHealth()` |
| `/api/cache/{key}` | GET | `handleGet()` |
| `/api/cache/{key}` | PUT | `handlePut()` |
| `/api/cache/{key}` | DELETE | `handleDelete()` |
| * | * | 404 |

Key extraction: URL-decode path suffix after `/api/cache/`.

### 7.2 DTO mapping

```
ReadResult.FOUND     → CacheResponse { status, value, vectorClock }
ReadResult.NOT_FOUND → CacheResponse { status: "NOT_FOUND" }
ReadResult.CONFLICT  → CacheResponse { status: "CONFLICT", siblings[] }

PutRequest           → CacheService.put(key, value [, ttlMillis])
```

### 7.3 Server configuration

```java
HttpServer.create(InetSocketAddress(port), 0)
server.createContext("/", controller)          // single handler, path-based routing
server.setExecutor(Executors.newFixedThreadPool(8))
```

Thread pool size: 8 fixed threads. Each request is handled independently; underlying `ConcurrentHashMap` storage is thread-safe.

---

## 8. Storage & Eviction Design

### 8.1 Storage engine hierarchy

```
StorageEngine (interface)
├── InMemoryStorageEngine     — unbounded, no eviction (legacy/default for CacheNode())
└── BoundedStorageEngine      — maxCapacity + EvictionPolicy
```

### 8.2 Put logic in BoundedStorageEngine

```
put(key, entry):
    if key NOT in store AND store.size >= maxCapacity:
        evictUntilCapacityAvailable()

    isUpdate = store.containsKey(key)
    store.put(key, entry)

    if isUpdate: policy.keyAccessed(key)
    else:        policy.keyInserted(key)
```

Updates to existing keys do **not** trigger eviction.

### 8.3 Per-node isolation

Each `CacheNode` owns its own `BoundedStorageEngine`. Eviction runs **independently per node**. A key replicated to 3 nodes occupies capacity on all 3 engines.

---

## 9. Failure Handling

### 9.1 Failure modes

| Scenario | Behavior |
|----------|----------|
| Node temporarily down | `markNodeUnavailable()` → hinted handoff on writes; skipped on reads |
| Node recovers | `markNodeAvailable()` → hint replay |
| Node permanently removed | `deregisterNode()` → removed from ring; preference list shrinks |
| Write quorum not met | `QuorumException` thrown → HTTP 500 |
| Expired key | Treated as miss; lazy delete on read |
| Concurrent siblings | `CONFLICT` returned; no auto-merge |
| Eviction pressure | LRU/LFU victim evicted before new insert |
| Empty ring | `IllegalStateException` on any key operation |

### 9.2 Unavailable vs deregistered

| Operation | In ring? | Receives reads? | Receives writes? | Hint target? |
|-----------|----------|-----------------|------------------|--------------|
| `markNodeUnavailable` | Yes | No | No (hinted instead) | Yes |
| `deregisterNode` | No | No | No | No |

---

## 10. Concurrency Model

| Component | Thread safety |
|-----------|---------------|
| `ConcurrentHashMap` (storage) | Thread-safe |
| `LRUEvictionPolicy` | `synchronized` methods |
| `LFUEvictionPolicy` | `synchronized` methods |
| `ConsistentHashRing` | **Not thread-safe** — single-threaded bootstrap assumed |
| `HintedHandoffStore` | **Not thread-safe** — safe with fixed thread pool if one writer per key; production would need locking |
| `NodeAvailabilityTracker` | **Not thread-safe** — same caveat |

The HTTP server dispatches concurrent requests. In practice, distinct keys hash to independent storage operations, but the ring and hint store would need synchronization for a production multi-threaded deployment.

---

## 11. Configuration & Constants

| Constant | Value | Location |
|----------|-------|----------|
| `DEFAULT_VIRTUAL_NODES` | 150 | `ConsistentHashRing` |
| `ReplicationConfig.DEFAULT` | N=3, R=2, W=2 | `ReplicationConfig` |
| `DEFAULT_PORT` | 8080 | `CacheApplication` |
| `DEFAULT_CAPACITY` | 100 keys/node | `CacheApplication` |
| `DEFAULT_NODE_COUNT` | 3 | `CacheApplication` |
| HTTP thread pool | 8 | `CacheApplication` |
| Hash function | MD5 (first 8 bytes) | `ConsistentHashRing` |

### Quorum validity rule

```
N > 0, R > 0, W > 0
R ≤ N, W ≤ N
R + W > N
```

With N=3, R=2, W=2: system remains available with 1 replica down and guarantees at least one overlapping node between any read and write quorum.

---

## 12. Extension Points

| Extension | Interface / Class | How to extend |
|-----------|-------------------|---------------|
| Storage backend | `StorageEngine` | Implement interface (e.g. RocksDB, Redis) |
| Eviction policy | `EvictionPolicy` | Add new policy + `EvictionPolicyType` enum value |
| Replication strategy | `ReplicationManager` | Subclass or inject strategy for sync/async writes |
| Transport | `CacheService` | Replace direct storage calls with RPC client |
| Conflict merge | `ReadResult` consumer | Client-side merge function on `CONFLICT` siblings |
| Membership | `ConsistentHashRing` | Add gossip listener to call `addNode`/`removeNode` dynamically |
| Serialization | `CacheController` DTOs | Swap Gson for Jackson/Protobuf |

### Recommended next implementation steps

1. **NetworkNodeClient** — HTTP/gRPC stub wrapping `StorageEngine` operations remotely
2. **GossipMembership** — periodic heartbeat → `markNodeUnavailable` / `markNodeAvailable`
3. **MerkleTreeSync** — background anti-entropy between replica pairs
4. **Test harness** — JUnit tests for ring distribution, quorum edge cases, clock dominance

---

## Appendix A — Package Dependency Graph

```mermaid
graph TD
    A[controller] --> B[service]
    A --> D[dto]
    A --> E[model]
    B --> F[hashing]
    B --> G[replication]
    B --> E
    G --> F
    G --> E
    F --> E
    H[storage] --> E
    H --> I[eviction]
    E --> I
```

No circular dependencies. `model` and `eviction` are leaf packages.

---

## Appendix B — Key Design Decisions

| Decision | Choice | Rationale |
|----------|--------|-----------|
| In-process simulation | Direct method calls | Focus on Dynamo algorithms first |
| MD5 ring hash | 64-bit token | Simple, deterministic, matches Dynamo-style rings |
| 150 virtual nodes | Per physical node | Good load balance without excess memory |
| Sloppy quorum | Hints count toward W | Availability during partial failures |
| Immutable vector clocks | `increment()` returns new instance | Safer replication without shared mutation |
| JDK HttpServer | No Spring Boot | Minimal dependencies, easy to understand |
| Conflict exposure | HTTP 409 to client | Matches Dynamo's client-side merge model |
| Per-node eviction | Independent engines | Each replica manages its own memory budget |

---

## Related Documents

| Document | Link |
|----------|------|
| Project README | [../README.md](../README.md) |
| High-Level Design | [HLD.md](./HLD.md) |
| Docs index | [README.md](./README.md) |
| Dynamo paper | [SOSP 2007](https://www.allthingsdistributed.com/files/amazon-dynamo-sosp2007.pdf) |

---

*End of Low-Level Design document.*
