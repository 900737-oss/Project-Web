# ADR 0008: Send ClickLoggedEvent through RabbitMQ

- **Status:** Accepted
- **Date:** 2026-10-21
- **Revised:** 2026-12-01 — consolidate WebSocket and shared publication-recovery decisions implemented on 2026-11-30.
- **Deciders:** Team / feature card [0008](../features/0008-async_click_ingestion.md)

## Context

When someone opens a short URL, `links` publishes a `ClickLoggedEvent` (the type belongs to `clicks`). The seed project already saves the click and updates the stats in the background, using `@ApplicationModuleListener` and Modulith’s event registry, so the redirect does not wait for that work. The problem is that this only happens inside the same JVM. It does not reach the other replica, and that is not enough for Level 4 (weight 21) on feature [0008](../features/0008-async_click_ingestion.md).

The default Compose product starts RabbitMQ, and application replicas run with `docker,broker`. Other grown features already use Modulith `@Externalized` with queues that keep messages if a replica is down. If the same click is delivered twice, consumers must ignore the duplicate (`eventId`). If RabbitMQ is down, the user must still get a 307 redirect.

## Decision

1. Keep the current `ClickLoggedEvent` in the `clicks` package (`hash`, `occurredAt`, `eventId`), following this feature's specific instructor proposal. Durable cross-JVM transport and idempotent consumers are the new behavior; a renamed duplicate event is not added. The specific proposal is the basis for interpreting the general new-event wording for Level 3/4. No new instructor approval is claimed.
2. Mark `ClickLoggedEvent` with `@Externalized`, same idea as `ShortUrlUpdatedEvent`. Use a topic exchange such as `urlshortener.click-logged` and a routing key like `clicks.ClickLoggedEvent`.
3. `links` still publishes the event from `LinkService.redirect` during the redirect transaction. With the `broker` profile, Modulith sends it to RabbitMQ after the transaction commits. The HTTP handler does not wait for RabbitMQ. If the broker is down, `GET /{hash}` still returns 307. Incomplete `ClickLoggedEvent` rows stay in the JDBC publication registry; `IncompleteEventRepublisher` in `delivery.adapters.scheduling` (broker profile) resubmits durable integration publications on a short fixed delay, and `republish-outstanding-events-on-restart` covers app restarts.
4. Avoid handling the same click twice by splitting listeners with Spring profiles:
   - `!broker`: keep the seed listeners inside the process (`ClickRecorder` in `clicks`, `InProcessClickLoggedListener` in `analytics`).
   - `broker`: turn those off; give each module its own durable queue (`clicks` writes the log, `analytics` updates `LinkStats`) and read messages with `@RabbitListener`.
5. Keep the idempotency we already have ([ADR 0002](0002-atomic-upserts.md)): the same `eventId` is stored once in the click log and counted once in the stats.
6. Do not add a new business module. `clicks` owns the event type and log, `analytics` owns totals and the WebSocket read adapter, and `links` keeps publishing. Shared retry infrastructure belongs to `delivery`, as specified below. The hexagon rules and `ApplicationModules.verify()` must stay green.
7. `bootRun` without the `broker` profile keeps the in-process path. The Compose product (`docker compose up`) runs apps with `docker,broker`, so clicks cross replicas through RabbitMQ by default.
8. Expose `/api/stats/live/socket` through analytics' web adapter with a real WebSocket upgrade. JSON commands are `subscribe`, `unsubscribe`, `snapshot` (with `hash`) and `ping`; server frames are `stats`, `unsubscribed`, `pong`, or `error`. Stats contain `hash`, `totalClicks`, and `active`. The extra path segment avoids a collision with `GET /api/stats/{hash}`. This is feature 0008's Data Flow web protocol for Evaluation 3.4.
9. Publish `LinkStatsChangedEvent(hash)` from analytics' public base package when its representation changes. The owning adapter processes notifications asynchronously after commit, reads its own `GetLinkStats` primary port, and suppresses unchanged snapshots per subscription. The counter transaction does not wait for client I/O or for a second connection used to complete a notification publication. There is no timer polling statistics storage.
10. In Compose, relay live notification hashes over analytics' Redis Pub/Sub channel so clients on either replica receive committed data. Outside the docker profile, notify local clients without Redis; a Redis publish failure also permits local notification. Pub/Sub is not durable history: reconnect and resubscribe, or request a snapshot, to resynchronize.
11. Bound connections, subscriptions, incoming message size and outbound buffers. Send native server pings every 20 seconds. Validate the HTTP handshake, including same-origin, Upgrade/Connection headers, version and key. Before upgrading, reject invalid requests with complete Problem Details. nginx forwards HTTP/1.1 upgrade headers and uses a 75-second proxy read timeout.
12. Keep module-specific HTTP exception mappings inside their adapters and share only HTTP infrastructure that owns no module data. Unknown links and missing stats return complete errors, and unknown redirects do not publish a click. Compile package annotations, classify exposed DTOs and exceptions as port contracts, and keep both Modulith and SEMI_STRICT checks. JaCoCo explicitly gates LINE >=60%.

### Shared publication recovery (features 0004, 0006 and 0008)

The original periodic click retry is extended into the closed infrastructure module `delivery`. This shared decision is recorded here because the retry originated in feature 0008; [ADR 0004](0004-link-preview-broker.md) and [ADR 0006](0006-redis-redirect-cache.md) reference the same policy for their integration events.

- `delivery` owns transport recovery only. It does not own business records or import another module's internal API. Moving the common policy out of `clicks` keeps the event owners separate from transport retry.
- `IncompleteEventRepublisher` uses Modulith's bounded resubmission options, allowing only the public `ClickLoggedEvent`, `LinkPreviewRequestedEvent` and `ShortUrlUpdatedEvent` types. Publications must be at least five seconds old. The existing configurable fixed delay is retained, together with restart recovery.
- This restores click ingestion, preview fetching and the analytics active flag after broker recovery without replaying HTTP requests or restarting the applications. Each owning module still handles its own durable consumer and idempotency.
- Live SSE/WebSocket notifications are snapshots, not a replayable event log. Their event types are not added indiscriminately to this durable integration-event retry allowlist.
- The shared module and policy do not introduce a new grown feature or change the agreement weights.

## Consequences

- With the broker profile, a click can be processed by the replica that did not handle the redirect and the message is not lost if that replica was briefly down.
- The profile split keeps one active ingestion path. A repeated eventId remains deduplicated even if delivered more than once. Using `@Profile("!broker")` and `@Profile("broker")` avoids redundant local and broker work.
- Redirect speed does not depend on RabbitMQ being up. Duplicate deliveries are still filtered with `eventId`. Incomplete publishes are retried by the shared `delivery` republisher when the broker returns.
- Feature card 0008 points to this ADR. Defence evidence is the broker tests plus the Compose demo (queues, cross-replica script, broker-down recovery).
- CI keeps the seed tests green and adds `broker`-profile tests (Rabbit via Testcontainers) for the durable path.
- Clients can send commands and receive committed statistics over one persistent connection even when another replica consumes the click. The WebSocket adapter remains inside analytics, so clicks never takes ownership of totals.
- Asynchronous after-commit notifications prevent live delivery from retaining the original transaction connection. The PostgreSQL concurrency suite verifies that counter updates still complete under concurrent calls.
- Disconnected live clients resynchronize from persisted state; exactly-once delivery or historical replay is not promised for notification frames. The durable click log and analytics deduplication retain their own guarantees.

## Alternatives considered

| Option                                                          | Why rejected                                                                                                                   |
| --------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------ |
| Stay with only `@ApplicationModuleListener` in the same process | Does not reach the other app replica, not enough for weight 21 / Level 4 on feature 0008                                       |
| Create a brand-new event only for the broker                    | Not needed. The feature asks us to send `ClickLoggedEvent` and it already has `eventId`                                        |
| Use Kafka instead of RabbitMQ                                   | Compose and the other grown features already use RabbitMQ                                                                      |
| One shared queue for `clicks` and `analytics`                   | Competing consumers divide the messages, but both modules need every click. Each module therefore has its own durable queue. |
| Wait for RabbitMQ before returning the redirect                 | Breaks the rule that the broker being down must still leave the 307 in place                                                   |
| Save the click inside `LinkService.redirect` before answering   | Makes the redirect slower and ties it to DB/stats work, the seed already moved that off the request                            |
| Poll stats behind an endpoint labelled as streaming | Polling does not provide event-driven bidirectional Data Flow. |
| Keep connected-client notifications local to the consuming replica | The client connection can belong to the other replica or to nginx's other upstream. |
| Notify clients synchronously while finishing the counter transaction | Client I/O or a second publication-completion connection can block the original transaction and exhaust the pool under concurrency. |
| Retry every incomplete publication type indiscriminately | Durable integration recovery has an explicit scope; live snapshots are not a durable history. |

## Evidence (defence)

- [x] Code on branch `feature/0008-async-click-ingestion` (`@Externalized` on `ClickLoggedEvent`, broker adapters in `clicks` and `analytics`, `IncompleteClickLoggedRepublisher`).
- [x] Broker tests: `ClickLoggedBrokerTests` (delivery + idempotent `eventId`), `ClickBrokerDowntimeTests` (307 while down; automatic resubmit restores `totalClicks` without a second redirect).
- [x] Compose: `docker compose up --build -d --wait` shows durable queues `urlshortener.clicks.click-logged` and `urlshortener.analytics.click-logged` (2 consumers each); `scripts/test-async-click-ingestion.ps1` PASS (hash `1006`); manual broker stop/start recovered hash `100C` to `totalClicks: 1` without replaying the redirect.
- [x] `./gradlew check` green; `ModularityTests` still passes (no illegal imports between modules).

### Completion verified on 2026-11-30

- `RealtimeTransportTests` exercises actual WebSocket commands, committed updates, duplicate click IDs and unsubscription. `HttpContractTests` verifies complete REST and handshake errors.
- `ClickBrokerDowntimeTests` verifies click recovery and the shared recovery of previews and deactivations, without restart or manual request replay. `ClickLoggedBrokerTests` and the in-process/unknown-hash suites preserve the existing ingestion contract.
- `LinkStatsConcurrencyPostgresTests`, `ModularityTests` and the runtime-package annotation regression are included in the complete local gate. The verifier depth has not been relaxed.
- `scripts/verify_protocols.py` checks the upgrade, commands and statistics/deactivation push on app1, app2 and nginx. The full local `check bootJar`, Compose build, acceptance runner and k6 passed; see [technical validation](../technical-validation-2026-11-30.md). Remote CI for the unpushed changes remains unexecuted.
