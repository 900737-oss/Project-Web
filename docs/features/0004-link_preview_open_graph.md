# Feature: Link Preview / Open Graph Metadata

## Decision (required by 2 October)

**Owner module**: `preview` | **Event-coupled**: Y (`links` publishes the new `LinkPreviewRequestedEvent`; `preview` consumes it through RabbitMQ)

Fetches Open Graph title, image, and URL from the target asynchronously after creation. On `ShortUrlCreatedEvent`, `preview` stores a `PENDING` row. `links` publishes the new `LinkPreviewRequestedEvent` (`hash`, `target`, `eventId`) after storing the short URL; RabbitMQ delivers it to a consumer in `preview`, which fetches the page and updates the row to `READY` or `FAILED`. Exposes preview metadata on `GET /api/preview/{hash}`. Uses a circuit breaker for external fetches. The broker is included in the default Compose stack.

**Traps**: synchronous fetch on the redirect path adds latency; external sites may block HEAD/GET from server IPs; Open Graph parsing is fragile (Jsoup needs HTTPS + redirect following).

**Technology hints**: Jsoup; Resilience4j CircuitBreaker; listen to `ShortUrlCreatedEvent` → store `PENDING` → publish `LinkPreviewRequestedEvent` via the broker → consumer fetches and updates the row. See [ADR 0004](../adr/0004-link-preview-broker.md).

---

- **Weight:** 21
- **Event-coupled:** Y

---

## Later (after the 2 October agreement)


- **ADR:** [docs/adr/0004-link-preview-broker.md](../adr/0004-link-preview-broker.md)

### Acceptance criteria

- [x] `POST /api/link` returns **201** with `Location` and JSON `url` + `hash` without waiting for the metadata fetch; the `ShortUrlCreatedEvent` listener stores one `link_preview` row in `PENDING`. — `LinkPreviewOnCreatedTests`, `LinkPreviewBrokerTests`.
- [x] `GET /api/preview/{hash}` returns `PENDING` while the broker fetch is in progress, then polling reaches `FAILED` for an unreadable target within **20 seconds**. — `LinkPreviewBrokerTests`.
- [x] If the target cannot be read, the preview reaches `FAILED` while `GET /{hash}` continues to return **307** with `Location` equal to the target URL. — `LinkPreviewBrokerTests`.
- [x] Delivering the same `ShortUrlCreatedEvent` twice to the preview listener leaves exactly one `PENDING` row. The download request is a separate `LinkPreviewRequestedEvent`. — `LinkPreviewOnCreatedTests`, `LinkPreviewBrokerTests`.
- [x] `GET /api/preview/{hash}` returns **404** Problem Details (`type`, `title`, `status`, `detail`, `instance`) when no row exists. — `LinkPreviewHttpTests`.
- [x] After processing, querying `GET /api/preview/{hash}` directly on either Compose replica returns identical JSON for the same hash. — `scripts/test-preview-replicas.ps1`.
- [x] `GET /api/preview/{hash}` returns **200** with `status` `PENDING`, `READY`, or `FAILED` when that row exists. A `READY` response includes the available metadata; `image` may be `null` when the target page has no Open Graph image. — `LinkPreviewHttpTests`, Compose broker run.
- [x] HTML that contains `og:title`, `og:image`, and `og:url` fills those fields. When Open Graph title or image metadata is missing, the document `<title>` is used when available and the image remains `null`; a page with a document title and no `og:image` can reach `READY`. — `OpenGraphParserTests`, `FetchLinkPreviewTests`.
- [x] A fetch failure sets the row to `FAILED`; redelivery for the same hash leaves it `FAILED` without calling the fetch client again. After repeated target failures, the circuit breaker also stops further HTTP calls. — `OpenGraphClientTests`, `FetchLinkPreviewTests`.
- [x] A `LinkPreviewRequestedEvent` published by `links` is delivered through RabbitMQ to `preview`, whose consumer fetches and stores metadata. — `LinkPreviewBrokerTests`.
- [x] `docker compose up --build -d` builds the application images and starts the complete Compose stack from a clean checkout. Verified on 2026-11-24 from an exported `HEAD` with a fresh Compose project and database volume; `bootJar` completed and both replicas became healthy.

### Scale evidence

Level 4: `links` publishes a new event (`LinkPreviewRequestedEvent`) consumed by `preview` through RabbitMQ after commit. `LinkPreviewBrokerTests` verifies the event path, and the current Compose check verifies shared preview data across both replicas.

1. `LinkPreviewBrokerTests` creates a URL through `CreateShortUrl`, verifies `links` publishes the event, and waits for the Rabbit consumer in `preview` to store `READY` metadata.
2. `scripts/test-preview-replicas.ps1` creates a link through `app1` with an unreachable local target, polls until a terminal status, and compares the preview fields returned directly by `app1` and `app2`. It passed with both replicas returning the same `FAILED` JSON.
3. On 2026-11-24, an exported clean checkout of `HEAD` was built in an isolated Compose project with a fresh Postgres volume. `docker compose up --build -d` completed `bootJar`; Postgres, Redis, RabbitMQ, app1, app2, and the load balancer started, and both replicas became healthy. `scripts/test-preview-replicas.ps1` passed with identical preview JSON from app1 and app2.

To reproduce the cross-replica check from PowerShell at the project root:

```powershell
docker compose up --build -d
.\scripts\test-preview-replicas.ps1
```

### Coverage verification (2026-11-21)

`gradlew.bat check bootJar` passed with 81 tests, no skipped tests, failures or errors.
JaCoCo reports 214 of 214 lines covered in `preview` and 566 of 566 globally (100% line coverage).
The extended tests exercise HTTP errors, timeout, interruption with its flag preserved,
oversized responses, redirects, blank metadata fallback and recovery from failed previews.
The downloader uses explicit throws to preserve the same exception type, message and cause
while avoiding unreachable Kotlin bytecode after a `Nothing`-returning helper.

### Qualities

| Quality | Assessed | How to test |
| --- | --- | --- |
| **Correctness** | 5 | The acceptance criteria above; `./gradlew test --tests es.unizar.urlshortener.preview.*`. |
| **Scalability** | 3.5 | Scale evidence: new event externalized to Rabbit; cross-replica Compose run; `LinkPreviewBrokerTests`. |
| **Engineering** | 1.5 | AI disclosure below; ADR 0004; `ModularityTests`. Final gate: `./gradlew check` passed on this branch. |

**Indicative total:** 10 / 10

### AI disclosure

- **Tools / skills:** Cursor (Composer agent); OpenAI Codex.
- **Used for:** design of the `preview` module and broker path, implementation, tests, Compose wiring and a part of documentation. On 2026-11-21, Codex added HTTP failure, size limit, redirect, parser fallback and retry tests, and replaced the throwing helper with explicit throws so JaCoCo can record those executed paths.
- **Human-reviewed:** The original implementation and commands were reviewed by the feature owner. The 2026-11-21 coverage additions and exception refactor require human review.

## Technical completion — 30 November 2026

The original acceptance criteria remain applicable. [ADR 0004](../adr/0004-link-preview-broker.md) records the preview-specific decisions, including SSE and the bounded fetch. Shared durable publication recovery is documented in [ADR 0008](../adr/0008-click-logged-broker.md#shared-publication-recovery-features-0004-0006-and-0008).

### Event-Based web protocol: SSE

- `GET /api/preview/{hash}/events`, `Accept: text/event-stream`, sends the current preview followed by committed state changes; READY/FAILED closes the stream.
- Both Compose replicas and the load balancer receive the result over the same connection. Redis relays live notifications between replicas; the server does not poll storage.
- A reconnect receives the current snapshot. The API does not promise historical replay. Connections expire after 60 seconds and send keepalive comments every 15 seconds.
- A response that sends headers and stalls its body is cancelled by the two-second complete-download deadline. The row reaches FAILED inside the original 20-second acceptance window.
- Durable preview publications created while Rabbit is unavailable are now automatically retried by `delivery` after recovery.

Verification: `OpenGraphClientTests`, `RealtimeTransportTests`, `ClickBrokerDowntimeTests`, and `docker compose --profile verify run --rm acceptance`. Final command results are recorded in [technical validation](../technical-validation-2026-11-30.md).

AI disclosure for this completion: OpenAI Codex assisted with HTTP/deadline fixes, SSE and cross-replica delivery, regression tests and documentation. Validation is automated by the commands above; human review of these new changes is pending and is not claimed by the agent.
