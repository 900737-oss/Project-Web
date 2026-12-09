# Feature cards

The seed features have weight 0. The grown features use the entire agreement budget and each card links to its acceptance tests and architecture evidence.

## Seed (provided, not in agreement)

| ID | Feature | Owner | Event-coupled | Tests |
| --- | --- | --- | --- | --- |
| [0001](0001-create-short-url.md) | Create short URL | `links` | `ShortUrlCreatedEvent` | `POST /api/link`, `LinkFlowTests`, `CreateShortUrlConcurrency(Postgres)Tests` |
| [0002](0002-redirect-and-click-log.md) | Redirect and click log | `links` + `clicks` | `ClickLoggedEvent` | `GET /{hash}`, `LinkFlowTests`, `RecordClickIdempotency(Postgres)Tests` |
| [0003](0003-link-stats.md) | Link stats | `analytics` | `ShortUrlCreatedEvent`, `ClickLoggedEvent` | `GET /api/stats/{hash}`, `LinkFlowTests`, `LinkStatsConcurrency(Postgres)Tests`, `ProcessedClickEventPrune(Postgres)Tests` |

## Grown (index)

| ID | Feature | Owner module | Weight | Event-coupled | ADR |
| --- | --- | --- | --- | --- | --- |
| [0004](0004-link_preview_open_graph.md) | Link preview / Open Graph metadata | `preview` | 21 | `ShortUrlCreatedEvent`, `LinkPreviewRequestedEvent` | [0004](../adr/0004-link-preview-broker.md) |
| [0005](0005-csv-upload.md) | CSV upload | `links` | 13 | `ShortUrlCreatedEvent`, `CsvUploadCompletedEvent` | [0005](../adr/0005-csv-upload.md) |
| [0006](0006-redirect_cache_cross_replica.md) | Redirect cache with cross-replica invalidation | `links` | 21 | `ShortUrlUpdatedEvent` | [0006](../adr/0006-redis-redirect-cache.md) |
| [0007](0007-qr_code.md) | QR code generation | `links` | 8 | N | [0007](../adr/0007-qr-code.md) |
| [0008](0008-async_click_ingestion.md) | Async click ingestion | `clicks` | 21 | `ClickIngestionRequestedEvent` | [0008](../adr/0008-click-logged-broker.md) |

**Budget used:** 84 / 84 · **Grown:** 5 / ≥4 · **Event-coupled:** 4 / ≥2
