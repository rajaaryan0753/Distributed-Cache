# High-Level Design (HLD) — Distributed Cache

This document describes the **high-level architecture** of the Distributed Cache: system goals, component boundaries, data flows, and design tradeoffs. For class-level detail, algorithms, and sequence diagrams, see **[LLD.md](./LLD.md)**.

**Reference:** [Amazon Dynamo (SOSP 2007)](https://www.allthingsdistributed.com/files/amazon-dynamo-sosp2007.pdf)

---

## Table of Contents

1. [Purpose & Scope](#1-purpose--scope)
2. [System Context](#2-system-context)
3. [Architecture Overview](#3-architecture-overview)
4. [Functional Requirements](#4-functional-requirements)
5. [Non-Functional Requirements](#5-non-functional-requirements)
6. [Component Architecture](#6-component-architecture)
7. [Data Flow](#7-data-flow)
8. [Dynamo Concepts Mapping](#8-dynamo-concepts-mapping)
9. [CAP & Consistency Model](#9-cap--consistency-model)
10. [Deployment View](#10-deployment-view)
11. [Technology Choices](#11-technology-choices)
12. [Phased Implementation](#12-phased-implementation)
13. [Risks & Limitations](#13-risks--limitations)
14. [Future Architecture](#14-future-architecture)

---

## 1. Purpose & Scope

### 1.1 Purpose

Build an educational, Dynamo-inspired **distributed key-value cache** that demonstrates how large-scale systems achieve:

- **Partition tolerance** — data spread across many nodes
- **High availability** — reads/writes succeed during partial failures
- **Eventual consistency** — replicas converge over time; conflicts are detectable

### 1.2 In scope

| Capability | Status |
|------------|--------|
| Key-value put / get / delete | Implemented |
| Consistent hashing with virtual nodes | Implemented |
| Quorum replication (N, R, W) | Implemented |
| Vector clock conflict detection | Implemented |
| Hinted handoff | Implemented |
| Read repair | Implemented |
| REST API | Implemented |
| Per-node LRU/LFU eviction | Implemented |

### 1.3 Out of scope (current)

| Capability | Status |
|------------|--------|
| Real inter-node networking | Not implemented |
| Persistent storage | Not implemented |
| Gossip membership protocol | Not implemented |
| Merkle-tree anti-entropy | Not implemented |
| Authentication / authorization | Not implemented |
| Automatic conflict merge | Not implemented |

---

## 2. System Context

```mermaid
C4Context
    title System Context Diagram

    Person(dev, "Developer", "Runs demos or calls REST API")
    Person(app, "Application", "HTTP client storing session/cart data")
    System(dc, "Distributed Cache", "Partitioned replicated in-memory KV store")
    System_Ext(dynamo, "Dynamo Paper", "Architectural blueprint")

    Rel(dev, dc, "Console demos, curl")
    Rel(app, dc, "PUT / GET / DELETE")
    Rel(dc, dynamo, "Implements core algorithms")
```

### Stakeholders

| Stakeholder | Interest |
|-------------|----------|
| **Application developer** | Simple REST API for cache operations |
| **System learner** | Understand Dynamo concepts hands-on |
| **Contributor** | Extend with networking, persistence, tests |

---

## 3. Architecture Overview

![Architecture Diagram](./architecture-diagram.png)

### Logical layers

```
┌────────────────────────────────────────────────────────┐
│  EXTERNAL INTERFACE                                    │
│  REST API  ·  Programmatic API (CacheService)          │
├────────────────────────────────────────────────────────┤
│  COORDINATION                                          │
│  Key routing  ·  Replication  ·  Version reconciliation│
├────────────────────────────────────────────────────────┤
│  PARTITIONING                                          │
│  Consistent hash ring  ·  Preference lists             │
├────────────────────────────────────────────────────────┤
│  STORAGE (per node)                                    │
│  Bounded KV store  ·  Eviction  ·  TTL                 │
└────────────────────────────────────────────────────────┘
```

### Design principles

1. **Availability over strong consistency** — sloppy quorum and hinted handoff keep the system writable during failures
2. **Client-aware conflicts** — vector clocks detect siblings; merge is the client's job (Dynamo model)
3. **Decentralized placement** — consistent hashing removes the need for a central key directory
4. **Incremental complexity** — built in 5 phases, each adding one Dynamo concept

---

## 4. Functional Requirements

### FR-1: Key-Value Operations

| ID | Requirement |
|----|-------------|
| FR-1.1 | System shall store a string value under a string key |
| FR-1.2 | System shall retrieve a value by key |
| FR-1.3 | System shall delete a value by key |
| FR-1.4 | System shall support optional TTL per key |

### FR-2: Distribution

| ID | Requirement |
|----|-------------|
| FR-2.1 | Keys shall be partitioned across nodes via consistent hashing |
| FR-2.2 | Each key shall be replicated to N nodes on the ring |
| FR-2.3 | Adding/removing a node shall only affect adjacent key ranges |

### FR-3: Fault Tolerance

| ID | Requirement |
|----|-------------|
| FR-3.1 | System shall remain readable/writable when one replica is down (N=3, R=2, W=2) |
| FR-3.2 | Temporarily unavailable nodes shall receive hinted writes |
| FR-3.3 | Hints shall be replayed when the node recovers |
| FR-3.4 | Stale replicas shall be repaired on read |

### FR-4: Conflict Handling

| ID | Requirement |
|----|-------------|
| FR-4.1 | Concurrent writes shall be detected via vector clocks |
| FR-4.2 | Conflicting versions shall be returned to the caller (not silently merged) |

### FR-5: Capacity Management

| ID | Requirement |
|----|-------------|
| FR-5.1 | Each node shall enforce a configurable max key count |
| FR-5.2 | Eviction shall support LRU and LFU policies |

---

## 5. Non-Functional Requirements

| Category | Target (current) |
|----------|------------------|
| **Availability** | Tolerate 1 of 3 replicas down |
| **Latency** | In-process; sub-millisecond per operation |
| **Scalability** | Horizontal via adding ring nodes (simulated) |
| **Durability** | None — in-memory only |
| **Consistency** | Eventual; quorum-guaranteed overlap (R+W>N) |
| **Observability** | `/api/health` endpoint |
| **Portability** | Java 17, single JAR |

---

## 6. Component Architecture

```mermaid
graph TB
    subgraph presentation [Presentation Layer]
        CA[CacheApplication]
        CC[CacheController]
        M[Main - Demos]
    end

    subgraph service [Service Layer]
        CS[CacheService]
    end

    subgraph coordination [Coordination Layer]
        CHR[ConsistentHashRing]
        RM[ReplicationManager]
        RC[ReplicationConfig]
        HS[HintedHandoffStore]
        NAT[NodeAvailabilityTracker]
    end

    subgraph storage [Storage Layer]
        N1[CacheNode 1]
        N2[CacheNode 2]
        N3[CacheNode 3]
        BSE[BoundedStorageEngine]
        EP[EvictionPolicy]
    end

    CA --> CC
    CC --> CS
    M --> CS
    CS --> CHR
    CS --> RM
    RM --> CHR
    RM --> RC
    RM --> HS
    RM --> NAT
    CHR --> N1
    CHR --> N2
    CHR --> N3
    N1 --> BSE
    BSE --> EP
```

### Component summary

| Component | Layer | Responsibility |
|-----------|-------|----------------|
| `CacheController` | Presentation | HTTP ingress, JSON serialization |
| `CacheService` | Service | Single entry point for all cache ops |
| `ConsistentHashRing` | Coordination | Partition keys across nodes |
| `ReplicationManager` | Coordination | Quorum, hints, repair, version merge |
| `CacheNode` | Storage | Physical node + isolated storage |
| `BoundedStorageEngine` | Storage | Capacity-limited KV with eviction |

---

## 7. Data Flow

### 7.1 Write flow (high level)

```mermaid
flowchart LR
    A[Client PUT] --> B[CacheController]
    B --> C[CacheService]
    C --> D[Resolve coordinator via ring]
    D --> E[Increment vector clock]
    E --> F[Write to N replicas]
    F --> G{Replica available?}
    G -->|Yes| H[Direct write]
    G -->|No| I[Hinted handoff]
    H --> J{W quorum met?}
    I --> J
    J -->|Yes| K[201 Stored]
    J -->|No| L[500 Error]
```

### 7.2 Read flow (high level)

```mermaid
flowchart LR
    A[Client GET] --> B[CacheController]
    B --> C[CacheService.read]
    C --> D[Collect versions from replicas]
    D --> E[Prune dominated versions]
    E --> F{How many survivors?}
    F -->|0| G[404 Not Found]
    F -->|1| H[Read repair + 200 Found]
    F -->|2+| I[409 Conflict]
```

---

## 8. Dynamo Concepts Mapping

| Dynamo concept | Implementation | Phase |
|----------------|----------------|-------|
| Partitioning | `ConsistentHashRing` with virtual nodes | 1 |
| Replication | `ReplicationManager.getReplicaNodes(key, N)` | 2 |
| Quorum | `ReplicationConfig` (N=3, R=2, W=2) | 2 |
| Vector clocks | `VectorClock` on `CacheEntry` | 3 |
| Sloppy quorum | Hint counts toward W | 4 |
| Hinted handoff | `HintedHandoffStore` | 4 |
| Read repair | `readRepair()` on successful read | 4 |
| Application-managed conflict | HTTP 409 + siblings | 3 |
| Per-node storage | `BoundedStorageEngine` + eviction | 5 |
| ~~Merkle trees~~ | Not implemented | — |
| ~~Gossip~~ | Not implemented | — |

---

## 9. CAP & Consistency Model

### CAP positioning

```
         Consistency
              ▲
              │
              │   (not chosen —
              │    no strong linearizability)
              │
  Partition ──┼── Availability  ◄── Dynamo / this project
  Tolerance   │
              │
              └────────────────►
```

The system is **AP-oriented**:

- **Partition tolerant** — ring-based partitioning; nodes operate independently
- **Highly available** — quorum + hinted handoff allow ops during partial failure
- **Eventually consistent** — replicas converge via read repair; conflicts exposed via vector clocks

### Consistency guarantee (quorum)

With **R + W > N** (default: 2 + 2 > 3):

- Every read quorum overlaps every write quorum by at least one node
- A successful read after a successful write will see the latest committed version (unless a concurrent write created siblings)

This is **not linearizability** — two concurrent writers during a partition can still produce siblings.

---

## 10. Deployment View

### Current (single JVM)

```
┌─────────────────────────────────────────────┐
│                  JVM                         │
│  ┌──────────┐                               │
│  │ HttpServer│ :8080                        │
│  └────┬─────┘                               │
│       │                                      │
│  ┌────▼─────────────────────────────────┐   │
│  │ CacheService                          │   │
│  │  ┌─────────┐ ┌─────────┐ ┌─────────┐ │   │
│  │  │ Node 1  │ │ Node 2  │ │ Node 3  │ │   │
│  │  │ storage │ │ storage │ │ storage │ │   │
│  │  └─────────┘ └─────────┘ └─────────┘ │   │
│  └──────────────────────────────────────┘   │
└─────────────────────────────────────────────┘
```

### Target (multi-instance)

```
┌──────────┐   ┌──────────┐   ┌──────────┐
│  Node 1  │   │  Node 2  │   │  Node 3  │
│  :8001   │   │  :8002   │   │  :8003   │
│  + API   │   │  + API   │   │  + API   │
└────┬─────┘   └────┬─────┘   └────┬─────┘
     │              │              │
     └──────────────┼──────────────┘
                    │
            ┌───────▼───────┐
            │  Load Balancer │
            │  (any node)    │
            └───────▲───────┘
                    │
               ┌────┴────┐
               │ Clients │
               └─────────┘
```

Each node would run its own JVM with a `RemoteStorageEngine` adapter calling peer nodes over HTTP/gRPC.

---

## 11. Technology Choices

| Decision | Choice | Alternatives considered | Rationale |
|----------|--------|------------------------|-----------|
| Language | Java 17 | Kotlin, Go | Matches existing codebase |
| HTTP server | JDK HttpServer | Spring Boot, Javalin | Zero framework overhead |
| JSON | Gson | Jackson, manual | Lightweight, simple DTOs |
| Hashing | MD5 (64-bit) | SHA-256, MurmurHash | Dynamo-style ring positioning |
| Storage | ConcurrentHashMap | RocksDB, Redis | In-memory educational focus |
| Concurrency | Per-component locking | Full lock-free | Simpler to reason about |

---

## 12. Phased Implementation

```mermaid
timeline
    title Implementation Phases
    Phase 1 : Consistent Hashing : Key routing to primary node
    Phase 2 : Replication : N=3 replicas, R/W quorum
    Phase 3 : Vector Clocks : Conflict detection, siblings
    Phase 4 : Hinted Handoff : Read repair, failure tolerance
    Phase 5 : REST API + Eviction : HTTP interface, LRU/LFU
```

Each phase is independently demonstrable via `Main.java` console demos.

---

## 13. Risks & Limitations

| Risk | Impact | Mitigation (future) |
|------|--------|---------------------|
| Single JVM — no real distribution | Cannot test network partitions realistically | Add RPC transport layer |
| In-memory storage | Data loss on crash | Pluggable persistent `StorageEngine` |
| No gossip | Manual node up/down | Gossip membership protocol |
| Thread-safety gaps in ring/hints | Race under high concurrency | Add proper locking |
| No monitoring | Hard to debug in production | Metrics + structured logging |
| Conflict burden on client | App must handle 409 siblings | Provide merge utility library |

---

## 14. Future Architecture

### Planned enhancements

```mermaid
graph LR
    subgraph now [Current]
        A[In-process nodes]
    end

    subgraph next [Next]
        B[HTTP RPC between nodes]
        C[Gossip membership]
        D[JUnit test suite]
    end

    subgraph later [Later]
        E[Merkle anti-entropy]
        F[Persistent storage]
        G[Docker Compose cluster]
    end

    now --> next --> later
```

### Recommended evolution path

1. **`RemoteStorageEngine`** — implement `StorageEngine` over HTTP to separate JVMs
2. **`GossipProtocol`** — heartbeat + failure detection → auto `markNodeUnavailable`
3. **`MerkleTreeSync`** — background replica reconciliation
4. **Client SDK** — wrapper that handles 409 conflicts with a merge function

---

## Related Documents

| Document | Link |
|----------|------|
| Project README | [../README.md](../README.md) |
| Low-Level Design | [LLD.md](./LLD.md) |
| Docs index | [README.md](./README.md) |
| Dynamo paper | [SOSP 2007](https://www.allthingsdistributed.com/files/amazon-dynamo-sosp2007.pdf) |

---

*End of High-Level Design document.*
