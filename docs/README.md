# Design Documentation

Architecture and design documents for the Distributed Cache project.

## Documents

| Document | Audience | Description |
|----------|----------|-------------|
| [HLD.md](./HLD.md) | Architects, reviewers, interviewers | High-Level Design — goals, system context, macro architecture, CAP tradeoffs |
| [LLD.md](./LLD.md) | Developers, contributors | Low-Level Design — classes, algorithms, sequence diagrams, data models |

## Architecture Diagram

One-page system overview:

![Distributed Cache Architecture](./architecture-diagram.png)

## Reading Order

1. **[../README.md](../README.md)** — project overview, API reference, getting started
2. **[HLD.md](./HLD.md)** — understand *what* the system does and *why*
3. **[LLD.md](./LLD.md)** — understand *how* it is built internally

## External Reference

- [Amazon Dynamo (SOSP 2007)](https://www.allthingsdistributed.com/files/amazon-dynamo-sosp2007.pdf) — original paper this project is based on
