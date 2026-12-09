# Presentation and defence

## Five-minute presentation

1. Explain the four closed Spring Modulith modules and the event flows below.
2. Present ownership from the local `TEAM.md` and the five [grown features](features/README.md). The agreed budget is 84, with four event-coupled features.
3. Show `./gradlew check`, `ModularityTests` and the [ADR log](adr/README.md). Explain how the PostgreSQL, RabbitMQ and Redis integration tests complement the two-replica Compose acceptance scripts.
4. Demo creation, redirection and statistics through nginx. Use the feature cards to choose a follow-up check and show the k6 summary.
5. Explain the scalability levels evidenced on the cards. CSV multipart and QR content negotiation demonstrate Call-Return. The broker and pub/sub paths support the architecture assessment.

## Architecture and event flows

```mermaid
flowchart LR
  Client --> nginx
  nginx --> app1
  nginx --> app2
  app1 --> PostgreSQL
  app2 --> PostgreSQL
  app1 --> Redis
  app2 --> Redis
  app1 --> RabbitMQ
  app2 --> RabbitMQ
```

Each replica runs the same four modules. Their base packages expose integration events and their adapters own access to the infrastructure.

| Event | Producer | Consumer and transport |
| --- | --- | --- |
| `ShortUrlCreatedEvent` | `links` | `analytics` initializes stats and `preview` initializes its pending record, via Modulith |
| `LinkPreviewRequestedEvent` | `links` | `preview` fetches metadata via RabbitMQ |
| `ShortUrlUpdatedEvent` | `links` | `links` invalidates the cache after commit and via Redis Pub/Sub. With RabbitMQ, `links` can repeat eviction and `analytics` marks stats inactive |
| `CsvUploadCompletedEvent` | `links` | `analytics` stores one summary per upload via Modulith |
| `ClickIngestionRequestedEvent` | `links` | `clicks` appends a row and `analytics` increments the counter via separate RabbitMQ queues |
| `ClickLoggedEvent` | `links` in local development | `clicks` and `analytics` process the click in-process |

## Live demo

Start with the three HTTP requests from the [README](../README.md#demo-and-defence). For the selected hash:

- Preview via `GET /api/preview/{hash}`. Poll from `PENDING` to `READY` when the target is reachable, or `FAILED` if the fetch fails.
- Download PNG via `GET /api/link/{hash}/qr` with `Accept: image/png`. Scan it to open the public short URL. QR image requests leave the click count unchanged.
- Deactivate via `POST /api/link/{hash}/deactivate` with the configured `X-Admin-Token`. Expect `204`, then `410` on the next redirect and eventually `active: false` in stats with the previous click total.
- Run the CSV Compose acceptance script to show batch upload, row outcomes, and the completion summary stored by analytics. Use the [feature card](features/0005-csv-upload.md) for the contract and evidence.
