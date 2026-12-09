# Feature: Redirect and click log

## Decision

**Owner module**: `links` (redirect) + `clicks` (log) | **Event-coupled**: Y (`ClickLoggedEvent`)

Look up a short URL by hash, return **307** to the target, and append a permanent click-log row through asynchronous click ingestion. Unknown hashes return **404**.

**Traps**: stateless redirect (no `HttpSession`); the redirect response must complete independently of click ingestion.

**Technology hints**: `307 Temporary Redirect` with a `Location` header. Local development uses `ClickLoggedEvent` and Compose uses `ClickIngestionRequestedEvent` as described in [feature 0008](0008-async_click_ingestion.md).

---

- **Weight:** 0 (seed)
- **Event-coupled:** Y
