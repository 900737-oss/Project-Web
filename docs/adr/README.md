# Architecture Decision Records (ADRs)

Each record links to the implementation and a test or command for the defence. Run `./gradlew test --tests '*ModularityTests'` to verify the architecture and generate diagrams in `build/spring-modulith-docs/`.

- [0001](0001-modulith-and-hexagon.md) — closed Modulith modules and jMolecules hexagons.
- [0002](0002-atomic-upserts.md) — atomic click counters and event idempotency.
- [0003](0003-sequence-short-codes.md) — sequence-backed short codes.
- [0004](0004-link-preview-broker.md) — preview module and broker-backed fetch.
- [0005](0005-csv-upload.md) — CSV upload and asynchronous analytics summaries.
- [0006](0006-redis-redirect-cache.md) — shared redirect cache and cross-replica invalidation.
- [0007](0007-qr-code.md) — asynchronous QR code generation.
- [0008](0008-click-logged-broker.md) — dedicated event for broker-backed click ingestion.

New decisions use the [template](0000-TEMPLATE.md). The [feature index](../features/README.md) maps each feature to its decision.
