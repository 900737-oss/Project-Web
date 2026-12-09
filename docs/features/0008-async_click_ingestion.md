# Feature: Async Click Ingestion via Outbox and Broker

## Decision

**Owner module**: `clicks` | **Event-coupled**: Y (`links` publishes the new `ClickIngestionRequestedEvent` and RabbitMQ delivers it to `clicks` and `analytics`)

A successful redirect returns 307 and schedules click ingestion. In Compose, `links` creates and publishes one `ClickIngestionRequestedEvent` during the redirect transaction. The new public event type belongs to `clicks` and carries `hash`, `occurredAt` and `eventId`. Spring Modulith sends it to RabbitMQ after commit, where two durable queues deliver it independently to the click log and analytics. The JDBC event registry retains incomplete publications for retry after an outage. The default local profile uses the in-process `ClickLoggedEvent`.

**Traps**: Waiting for the broker can delay redirects. At-least-once delivery must preserve `eventId` to avoid double increments. The new event keeps the existing routing key and payload fields so the consumers can read older queued publications.

**Technology hints**: Spring Modulith `@Externalized` and JDBC Event Publication Registry, RabbitMQ, `@RabbitListener` and scheduled resubmission.

---

- **Weight:** 21
- **Event-coupled:** Y
- **ADR:** [0008](../adr/0008-click-logged-broker.md)

## Acceptance criteria

- [x] Without the `broker` profile, a successful redirect returns 307 and `GET /api/stats/{hash}` eventually reports the click. `ClickInProcessIngestionTests`.
- [x] A missing hash returns 404 Problem Detail without recording a click. `ClickUnknownHashTests`.
- [x] With `broker`, a successful redirect returns 307 with the original target in `Location` while click ingestion runs asynchronously. It publishes exactly one `ClickIngestionRequestedEvent` with the redirected hash, and Spring Modulith sends it to RabbitMQ after commit. Its delivery appends one row in `clicks` and increments the per-hash total in `analytics`. [`ClickLoggedBrokerTests`](../../src/test/kotlin/es/unizar/urlshortener/clicks/ClickLoggedBrokerTests.kt) and the [Compose acceptance script](../../scripts/test-async-click-ingestion.ps1).
- [x] The click log and analytics count a shared `eventId` once when RabbitMQ delivers legacy `ClickLoggedEvent` and new `ClickIngestionRequestedEvent` messages for the same click. `ClickLoggedBrokerTests`.
- [x] With RabbitMQ stopped, the redirect still returns 307. After RabbitMQ restarts, the persisted publication is delivered and the count reaches 1 without repeating the redirect. `ClickBrokerDowntimeTests`.
- [x] A redirect on app1 is visible in stats queried on app2 or through nginx. [Compose acceptance script](../../scripts/test-async-click-ingestion.ps1).

## Scale evidence

**Level 4 (weight 21).** The new `ClickIngestionRequestedEvent` crosses module boundaries from `links` to `clicks` and `analytics` through RabbitMQ. Each consumer module has a durable queue, `urlshortener.clicks.click-logged` and `urlshortener.analytics.click-logged` respectively. Run `./gradlew test --tests '*ClickLoggedBrokerTests' --tests '*ClickBrokerDowntimeTests'` with Docker to check which event type is published, broker delivery, deduplication and recovery. With the Compose stack running, `pwsh -File scripts/test-async-click-ingestion.ps1` redirects through app1 and verifies the click log and the resulting total through app2 and nginx.


- Run `./gradlew test --tests '*ClickLoggedBrokerTests' --tests '*ClickBrokerDowntimeTests'` with Docker to verify publication of the new event, broker delivery, deduplication and recovery after an outage.
- Start the stack with `docker compose up --build -d --wait` and run `pwsh -File scripts/test-async-click-ingestion.ps1` to redirect through app1 and verify the click log and totals on both replicas and through nginx.

On 2026-12-08, each click queue had two active consumers. A redirect on app1 produced one click row with one event ID and a total of 1 on both replicas and through nginx.

## Qualities

| Quality | Assessed | How to test |
| --- | --- | --- |
| Correctness | 5 | Run the local, broker and outage tests plus the Compose script. |
| Scalability | 3.5 | Verify publication of the new event, durable delivery to both modules and automatic recovery after the broker outage. |
| Engineering | 1.5 | Run `./gradlew check` and review ADR 0008 and the AI disclosure. |

**Indicative total:** 10 / 10

## AI disclosure

- **Tools / skills:** Cursor agent, Gemini, OpenAI Codex.
- **Used for:** feature planning and development roadmap; explaining Modulith/Rabbit click ingestion and related design choices; assistance with complex technical implementation to work more efficiently; improving adr and feature card wording.OpenAI Codex also helped implement `ClickIngestionRequestedEvent` and its compatibility tests.
- **Human-reviewed:** implementation, broker/outbox changes, tests, Compose verification and feature/adr documentation.
