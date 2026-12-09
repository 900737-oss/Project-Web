# Feature: Link stats

## Decision

**Owner module**: `analytics` | **Event-coupled**: Y (`ShortUrlCreatedEvent`, `ClickLoggedEvent`)

Maintain per-hash `LinkStats` (with processed click IDs retained for deduplication, see ADR 0002): zeroed on `ShortUrlCreatedEvent`, incremented on `ClickLoggedEvent`. Expose totals via `GET /api/stats/{hash}`. Unknown hashes return **404** Problem Detail.

**Traps**: `analytics` must never import `links` or `clicks` internals — it only consumes events from their base packages; computing totals on every request is O(N), materialise a read model instead.

**Technology hints**: Modulith listeners for creation and local click events, a RabbitMQ consumer for Compose click ingestion, and atomic HQL upserts for the `LinkStats` read model.

---

- **Weight:** 0 (seed)
- **Event-coupled:** Y
