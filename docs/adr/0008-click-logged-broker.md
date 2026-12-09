# ADR 0008: Broker-backed click ingestion with ClickIngestionRequestedEvent

- **Status:** Accepted
- **Date:** 2026-10-21
- **Deciders:** Team H / feature card [0008](../features/0008-async_click_ingestion.md)

## Context

The seed handles `ClickLoggedEvent` asynchronously inside a single process. Feature [0008](../features/0008-async_click_ingestion.md) commits to Level 4 (weight 21), which requires a new event type delivered through a broker from one module to another. Redirects must still return 307 during a broker outage, and duplicate delivery must produce a single click.

The original broker implementation externalized the seed event. The 2026-12-08 revision introduces `ClickIngestionRequestedEvent` as the dedicated event for broker-backed redirects. Previously queued messages and pending JDBC publications remain compatible.

### Modules and event

| Role | Module | Responsibility |
| --- | --- | --- |
| Publisher | `links` | Publishes `ClickIngestionRequestedEvent` after a successful redirect lookup in the `broker` profile. The `!broker` path publishes `ClickLoggedEvent`. |
| Event owner and click log | `clicks` | Owns both event types and records broker messages from `urlshortener.clicks.click-logged`. `ClickRecorder` handles local events. |
| Stats consumer | `analytics` | Updates `LinkStats` from the `urlshortener.analytics.click-logged` queue. `InProcessClickLoggedListener` handles local events. |

The new public `clicks.ClickIngestionRequestedEvent` carries `hash`, `occurredAt` and `eventId`. Spring Modulith externalizes it through Spring AMQP to the RabbitMQ exchange `urlshortener.click-logged`. The routing key `clicks.ClickLoggedEvent` is retained for compatibility with existing messages.

## Decision

1. Publish exactly one event from `LinkService.redirect` after a successful lookup, while the redirect transaction is open.
   - With `broker`, enabled on both Compose replicas, `links` creates and publishes a new `ClickIngestionRequestedEvent` with `hash`, `occurredAt` and a generated `eventId`. The event type belongs to the public API of `clicks`.
   - With `!broker`, used by default in `bootRun`, `links` publishes the seed `ClickLoggedEvent` for `ClickRecorder` and `InProcessClickLoggedListener`.
2. Spring Modulith externalizes `ClickIngestionRequestedEvent` after commit to the durable topic exchange `urlshortener.click-logged`. The `clicks` module consumes it through `urlshortener.clicks.click-logged` and `analytics` through `urlshortener.analytics.click-logged`. Each `@RabbitListener` receives the new event type and adapts it to a `ClickLoggedEvent` value with the same fields before calling its existing use case.
3. Keep the routing key `clicks.ClickLoggedEvent` for wire compatibility. Both event types use the same JSON fields and the legacy type retains its externalization metadata. The broker listeners can read older queued messages, and `IncompleteClickLoggedRepublisher` can retry pending JDBC publications of either type. `republish-outstanding-events-on-restart` covers app restarts.
4. Preserve idempotency using `eventId` in both consumers, as recorded in [ADR 0002](0002-atomic-upserts.md). `clicks` owns the event types and persistent log, `analytics` owns the totals, and `links` publishes from the redirect use case.

## Consequences

- The redirect can return 307 during a RabbitMQ outage. The JDBC event registry retains failed publications for retry after recovery.
- Either replica can process a broker message. Independent durable queues let the log and analytics consumers progress at their own pace.
- RabbitMQ can deliver the same event more than once. Both consumers use the original `eventId` to deduplicate, including across legacy and current messages.
- The broker event is part of the closed `clicks` module's public API. The existing Modulith and hexagonal tests verify the module boundaries.

## Alternatives considered

| Option | Why rejected |
| --- | --- |
| Keep click ingestion entirely in-process | Level 4 requires broker delivery across modules. |
| Externalize only `ClickLoggedEvent` | Weight 21 requires a new event type. |
| Publish both event types for every redirect | Can create two independent deliveries for one click. |
| Replace the exchange and routing key | Requires a second topology or a migration of previously queued and unpublished messages. |
| Use one shared queue for both consumers | The click log and analytics each need to receive every event and progress independently. |
| Wait for RabbitMQ before returning the redirect | A broker outage would delay or prevent the 307 response. |
| Use Kafka | Compose and the other grown features already use RabbitMQ. |

## Evidence (defence)

- [x] [New event type](../../src/main/kotlin/es/unizar/urlshortener/clicks/ClickIngestionRequestedEvent.kt), [legacy routing](../../src/main/kotlin/es/unizar/urlshortener/clicks/ClickLoggedEvent.kt), [profile-specific publisher](../../src/main/kotlin/es/unizar/urlshortener/links/adapters/config/LinksConfiguration.kt), [click consumer](../../src/main/kotlin/es/unizar/urlshortener/clicks/adapters/broker/ClickLoggedBroker.kt), [analytics consumer](../../src/main/kotlin/es/unizar/urlshortener/analytics/adapters/broker/ClickLoggedBrokerListener.kt) and [republisher](../../src/main/kotlin/es/unizar/urlshortener/clicks/adapters/scheduling/IncompleteClickLoggedRepublisher.kt).
- [x] [`ClickLoggedBrokerTests`](../../src/test/kotlin/es/unizar/urlshortener/clicks/ClickLoggedBrokerTests.kt) checks that the only click event published by a broker-profile redirect is one `ClickIngestionRequestedEvent`. It also checks redelivery with a shared `eventId` across both event types.
- [x] `./gradlew test --tests '*ClickLoggedEventTests' --tests '*ClickLoggedBrokerTests' --tests '*ClickBrokerDowntimeTests' --tests '*ModularityTests'` verifies routing, publication of the new event, compatible redelivery, outage recovery and module rules. `pwsh -File scripts/test-async-click-ingestion.ps1` verifies cross-replica delivery in Compose.
- [x] Module event flow in the `broker` profile.

```mermaid
flowchart LR
  links -->|"ClickIngestionRequestedEvent during redirect"| registry["Modulith JDBC event registry"]
  registry -->|"Externalized after commit"| RabbitMQ
  RabbitMQ -->|"clicks queue"| clicks
  RabbitMQ -->|"analytics queue"| analytics
```
