# Feature: Redirect Cache with Cross-Replica Invalidation

## Decision

**Owner module**: `links` | **Event-coupled**: Y (`links` publishes `ShortUrlUpdatedEvent` and `analytics` consumes it through RabbitMQ)

Active redirects use a shared Redis cache. Deactivating a link persists its inactive state and evicts the shared cache entry before returning. Analytics processes the update asynchronously and keeps the existing click total.

**Traps**: A concurrent cache fill can restore a stale target if it is allowed to outlive the eviction. Caching misses can hide a newly created link. Broker delivery can be delayed by an outage.

**Technology hints**: Redis with TTL and Pub/Sub, an after-commit cache eviction, a database row lock on a miss, and RabbitMQ for `ShortUrlUpdatedEvent`.

---

- **Weight:** 21
- **Event-coupled:** Y
- **ADR:** [0006](../adr/0006-redis-redirect-cache.md)

## Acceptance criteria

- [x] The first and repeated requests for an active hash return 307 with the target in `Location`. A cache hit reuses the target without another persistence lookup and still records the click. `RedirectCacheHitTests`.
- [x] The Docker profile caches redirect targets in shared Redis with the TTL configured by `urlshortener.links.redirect-cache-ttl`. `RedirectCacheRedisTests`.
- [x] A missing hash returns 404 Problem Detail and becomes resolvable on the first request after creation. An inactive row returns 410 Problem Detail and its removal changes the response to 404. The cache stores only active redirect targets. [Compose acceptance script](../../scripts/test-redirect-cache.ps1).
- [x] `POST /api/link/{hash}/deactivate` persists the deactivation and returns 204 with the correct admin token, 401 with a missing or incorrect token and 404 for an unknown hash. Repeating deactivation evicts the key without publishing a duplicate event, including while the first transaction's after-commit eviction is pending. `LinkDeactivationTests`, `RedirectCacheConcurrencyTests`.
- [x] After the deactivation transaction commits, the originating replica evicts the shared key before responding and sends a Redis Pub/Sub notification. Local development evicts its in-memory entry after commit. `RedirectCacheRedisTests`, `LinkDeactivationTests`.
- [x] A concurrent cache fill cannot restore an evicted target. Both replicas and nginx reject the old redirect immediately, including while RabbitMQ is stopped. `RedirectCacheConcurrencyPostgresTests` and the Compose script.
- [x] The broker externalizes `ShortUrlUpdatedEvent` to independent durable queues for `links` and `analytics`. Stats eventually return `active: false` and retain the click count. `ShortUrlUpdatedBrokerTests` and the Compose script.

**Verification evidence**

**Level 4.** The new `ShortUrlUpdatedEvent` crosses RabbitMQ from `links` to `analytics`. Run `./gradlew test --tests '*ShortUrlUpdatedBrokerTests'`. With Compose ready, `pwsh -File scripts/test-redirect-cache.ps1` checks both replicas and nginx, verifies immediate eviction while the Redis TTL is still positive, and repeats deactivation during a RabbitMQ outage. The script restores the broker after the check.

On 2026-12-08, the first redirect after deactivation returned 410 on both replicas and nginx with RabbitMQ running and with RabbitMQ stopped. The cache entries had more than 3,500 seconds left before the deactivation.

## Qualities

| Quality | Assessed | How to test |
| --- | --- | --- |
| Correctness | 5 | Run HTTP, Redis and concurrency tests plus the Compose cache acceptance script. |
| Scalability | 3.5 | Verify durable broker delivery and immediate invalidation on both replicas, including the outage case. |
| Engineering | 1.5 | Run `./gradlew check` and review ADR 0006 and the AI disclosure. |

**Indicative total:** 10 / 10

## AI disclosure

- **Tools / skills:** Copilot SDK in VS Code, Cursor agent, OpenAI Codex.
- **Used for:** Cache and broker implementation, HTTP contract and concurrency corrections, Redis test design, and final documentation review.
- **Human-reviewed:** the original implementation and historical Compose verification were reviewed; the revised contract and test results require review.
