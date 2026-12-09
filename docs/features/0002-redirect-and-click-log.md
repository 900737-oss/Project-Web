# Feature: Redirect and click log

## Decision

**Owner module**: `links` (redirect) + `clicks` (log) | **Event-coupled**: Y (`ClickLoggedEvent`)

Look up a short URL by hash, return **307** to the target, and append a permanent click-log row through asynchronous click ingestion. Unknown hashes return **404**.

**Traps**: stateless redirect (no `HttpSession`); the redirect response must complete independently of click ingestion.

**Technology hints**: `307 Temporary Redirect` with a `Location` header. Local development uses `ClickLoggedEvent` and Compose uses `ClickIngestionRequestedEvent` as described in [feature 0008](0008-async_click_ingestion.md).

---

- **Weight:** 0 (seed)
- **Event-coupled:** Y
- **ADR:** [`docs/adr/0001-modulith-and-hexagon.md`](../adr/0001-modulith-and-hexagon.md), [`docs/adr/0002-atomic-upserts.md`](../adr/0002-atomic-upserts.md)

## Acceptance criteria

- [x] `GET /{hash}` → **307** with `Location` = target — `LinkFlowTests`
- [x] Unknown hash → **404** — `LinkFlowTests`
- [x] Successful redirect leads to click side-effect — `LinkFlowTests` reaches `totalClicks=1` (via analytics)
- [x] A redelivered `ClickLoggedEvent` (same `eventId`) is logged once — `RecordClickIdempotency(Postgres)Tests`

The product-level load command for this weight-0 seed feature is documented in the [README](../../README.md#run-the-load-test).

## Qualities

| Quality | Assessed | How to test |
| --- | --- | --- |
| **Correctness** | **5** | `LinkFlowTests`: 307 with `Location`, unknown hash → 404, and the click side-effect via stats. |
| **Scalability** | **0** | Weight-0 seed feature. |
| **Engineering** | **1.5** | ADR `0001` + `ModularityTests` green; `./gradlew check` green; AI disclosure present. |

**Indicative total:** 6.5 / 10 (seed, weight 0)

## AI disclosure

- **Used for:** Adapting the seed feature from 25-26 course code to the 26-27 course code.
- **Human-reviewed:** The instructor reviewed the code and verified the correctness of the adaptation.
- **Cursor agent (Claude):** `eventId` on `ClickLoggedEvent`, idempotent `RecordClickService` (unique `click.event_id`), `RecordClickIdempotency(Postgres)Tests`.
- **OpenAI Codex:** Updated the delivery card and checked the shared Gradle and Compose verification paths.
