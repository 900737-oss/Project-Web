# Feature: Link stats

## Decision

**Owner module**: `analytics` | **Event-coupled**: Y (`ShortUrlCreatedEvent`, `ClickLoggedEvent`)

Maintain per-hash `LinkStats` (with processed click IDs retained for deduplication, see ADR 0002): zeroed on `ShortUrlCreatedEvent`, incremented on `ClickLoggedEvent`. Expose totals via `GET /api/stats/{hash}`. Unknown hashes return **404** Problem Detail.

**Traps**: `analytics` must never import `links` or `clicks` internals — it only consumes events from their base packages; computing totals on every request is O(N), materialise a read model instead.

**Technology hints**: Modulith listeners for creation and local click events, a RabbitMQ consumer for Compose click ingestion, and atomic HQL upserts for the `LinkStats` read model.

---

- **Weight:** 0 (seed)
- **Event-coupled:** Y
- **ADR:** [`docs/adr/0001-modulith-and-hexagon.md`](../adr/0001-modulith-and-hexagon.md), [`docs/adr/0002-atomic-upserts.md`](../adr/0002-atomic-upserts.md)

## Acceptance criteria

- [x] `ShortUrlCreatedEvent` → zeroed stats — create then eventually readable stats in flow
- [x] `ClickLoggedEvent` → increment — `LinkFlowTests` asserts `"totalClicks\":1` after redirect
- [x] Concurrent clicks are all counted; a late `ShortUrlCreatedEvent` does not reset them — `LinkStatsConcurrencyTests`
- [x] A redelivered click (same `eventId`), sequential or concurrent, is counted once — `LinkStatsConcurrencyTests`
- [x] Processed click ids older than the configured retention are pruned daily — `ProcessedClickEventPruneTests`
- [x] Unknown hash → **404** Problem Detail on `GET /api/stats/{hash}` — `LinkFlowTests`

The product-level load command for this weight-0 seed feature is documented in the [README](../../README.md#run-the-load-test).

## Qualities

| Quality | Assessed | How to test |
| --- | --- | --- |
| **Correctness** | **5** | `LinkFlowTests` reaches `totalClicks=1` and `GET /api/stats/missing-hash` returns 404. |
| **Scalability** | **0** | Weight-0 seed feature. |
| **Engineering** | **1.5** | ADR `0001` + `ModularityTests` green; `./gradlew check` green; AI disclosure present. |

**Indicative total:** 6.5 / 10 (seed, weight 0)

## AI disclosure

- **Used for:** Adapting the seed feature from 25-26 course code to the 26-27 course code.
- **Cursor agent (Claude)** was used for the atomic counter (ADR 0002): `JpaLinkStatsRepository`, `JpaLinkStatsStore`, `LinkStatsService`, processed-event ids (`ProcessedClickEventEntity`) and their scheduled prune (`ProcessedClickEventPruner`), `LinkStatsConcurrencyTests`, `ProcessedClickEventPruneTests`, and this card's updates.
- **Human-reviewed:** The instructor reviewed the code and verified the correctness of the adaptation.
- **OpenAI Codex:** Updated the delivery card and checked the shared Gradle and Compose verification paths.
