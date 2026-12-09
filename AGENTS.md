# Agent guidance — urlshortener

## Product

**Product = Boot jar(s) + this Compose file**, not "jar on localhost only."

## Commands

```bash
./gradlew bootRun              # Day-to-day: in-memory HSQLDB on :8080 (stop before Compose; same port)
./gradlew check                # All gates: ktlint + detekt + test + JaCoCo (60%)
./gradlew test                 # Modulith verify + hexagonal ArchUnit + flow test; JaCoCo per module under build/reports/jacoco/<module>/html
./gradlew test --tests '*PostgresTests'  # Concurrency cases on Postgres via Testcontainers (needs Docker; skipped without it)
./gradlew ktlintFormat         # Auto-fix style issues
./gradlew bootJar
docker compose up --build      # Graded product: Postgres + Redis + RabbitMQ + app1 + app2 + nginx on :8080
docker compose logs -f app1 app2 rabbit
docker compose --profile load run --rm k6
# or from host:
BASE_URL=http://localhost:8080 k6 run scripts/load.k6.js
bash scripts/scale-baseline.sh
```

## Module map (provided)

Each package below is a **Modulith application module**. Own your feature in one owner module; talk to others **only via events** in the base package (never import another module’s `domain` / `application` / `adapters`).

### Ownership

| Module      | Own                                                                                 | Do not                       |
|-------------|-------------------------------------------------------------------------------------|------------------------------|
| `links`     | Create, redirect and deactivate short URLs, redirect cache, CSV import and QR rendering | Click history or `LinkStats` |
| `clicks`    | Append-only click log and the `ClickLoggedEvent` and `ClickIngestionRequestedEvent` types | Totals / `/api/stats`; publishing click events |
| `analytics` | Per-hash counters (`LinkStats`, `UpdateLinkStats`, `GetLinkStats`) and CSV upload summaries | Raw click rows |
| `preview`   | Open Graph previews and asynchronous fetching                                      | Link records or other modules' persistence |

### HTTP API

| Module      | Endpoints                       |
|-------------|---------------------------------|
| `links`     | `POST /api/link` (form or multipart `url`), `GET /{hash}`, `POST /api/link/{hash}/deactivate`, `POST /api/link/csv`, `GET /api/link/{hash}/qr` |
| `analytics` | `GET /api/stats/{hash}`         |
| `clicks`    | —           |
| `preview`   | `GET /api/preview/{hash}` |

### Events

| Event | Type package | Publisher | When | Payload |
| --- | --- | --- | --- | --- |
| `ShortUrlCreatedEvent` | `links` | `links` (`LinkService.create`) | After a short URL is persisted | `hash`, `target`, `createdAt` |
| `ClickLoggedEvent` | `clicks` | `links` (`LinkService.redirect`) | After a successful redirect lookup outside the Spring `broker` profile | `hash`, `occurredAt`, `eventId` |
| `ClickIngestionRequestedEvent` | `clicks` | `links` (`LinkService.redirect`) | After a successful redirect lookup with the Spring `broker` profile | `hash`, `occurredAt`, `eventId` (deduplicated via [ADR 0002](docs/adr/0002-atomic-upserts.md); externalization and wire compatibility in [ADR 0008](docs/adr/0008-click-logged-broker.md)) |
| `ShortUrlUpdatedEvent` | `links` | `links` (`LinkService.deactivate`) | After a short URL is deactivated | `hash`, `active`, `updatedAt` ([ADR 0006](docs/adr/0006-redis-redirect-cache.md)) |
| `LinkPreviewRequestedEvent` | `links` | `links` (`LinkService.create`) | After a short URL is stored | `hash`, `target`, `eventId` ([ADR 0004](docs/adr/0004-link-preview-broker.md)) |
| `CsvUploadCompletedEvent` | `links` | `links` (`CsvUploadCompletionEventPublisher`) | After processing a valid CSV upload | `uploadId`, `total`, `created`, `rejected`, `occurredAt` ([ADR 0005](docs/adr/0005-csv-upload.md)) |

| Module | Publishes | Consumes |
| --- | --- | --- |
| `links` | `ShortUrlCreatedEvent`, `ClickLoggedEvent`, `ClickIngestionRequestedEvent`, `ShortUrlUpdatedEvent`, `LinkPreviewRequestedEvent`, `CsvUploadCompletedEvent` | `ShortUrlUpdatedEvent` for redirect-cache invalidation |
| `clicks` | — | `ClickLoggedEvent` in-process (`!broker`); `ClickIngestionRequestedEvent` via `urlshortener.clicks.click-logged` (`broker`) |
| `analytics` | — | `ShortUrlCreatedEvent` and `CsvUploadCompletedEvent` in-process; `ClickLoggedEvent` in-process (`!broker`) or `ClickIngestionRequestedEvent` via `urlshortener.analytics.click-logged` (`broker`); `ShortUrlUpdatedEvent` in-process or via RabbitMQ |
| `preview` | — | `ShortUrlCreatedEvent` in-process; `LinkPreviewRequestedEvent` via RabbitMQ |

`clicks` owns the permanent click log. `analytics` owns one `LinkStats` row per hash, CSV upload summaries and the IDs it retains for click deduplication. The processed IDs contain no hash and are pruned after `urlshortener.analytics.processed-click-retention` ([ADR 0002](docs/adr/0002-atomic-upserts.md)). Place a feature in the module that owns its data, or record the new module in an ADR.

Each Modulith module is a **closed** application module with an internal hexagon:

- **Public API** = base package only (integration events such as `ShortUrlCreatedEvent`, `ClickLoggedEvent`, `ShortUrlUpdatedEvent`)
- **Internal** = `domain` (where present), `application` (use cases + jMolecules ports), `adapters.*` (web, persistence, events, tech)
- **Hexagon** = jMolecules stereotypes; verified via `ensureHexagonal(SEMI_STRICT)` in `ModularityTests`

Do **not** break `ApplicationModules.verify()`. Prefer events over cross-module bean injection. Do not import another module’s `domain`, `application`, or `adapters` packages.

## Decisions

Grown changes that affect modules, hexagon enforcement, events, or specialised tech need an ADR under [`docs/adr/`](docs/adr/README.md) (template [`0000-TEMPLATE.md`](docs/adr/0000-TEMPLATE.md)). Seed rationale: [`0001-modulith-and-hexagon.md`](docs/adr/0001-modulith-and-hexagon.md).

## Grown (students)

The technology rubric scores Call-Return, Event-Based and Data Flow in distinct grown features. Web UI is not graded. The [feature index](docs/features/README.md) records the agreed weights and architecture levels. The defence packet consists of feature cards, the ADR log and a live Compose demo.

## Engineering quality ticks

**Hard gates** (any missing → **Engineering = 0**):

1. **AI disclosure** — required on the feature card (tools used **or** explicit “no AI assistance”)
2. **QA gate** — `./gradlew check` green (ktlint + detekt + test + JaCoCo ≥60%); CI must not be red

**With both gates present**, score the architecture ticks (an ADR records a locked choice — module, event, broker, or tech — not a mandatory new event on every card):

| ADR filed | `ModularityTests` green | Engineering |
| --- | --- | --- |
| Yes | Yes (`ApplicationModules.verify()` + `ensureHexagonal(SEMI_STRICT)`) | **1.5** |
| Exactly one | — | **0.75** |
| No | No | **0** |

## Feature cards

Seed (weight 0): [`0001`](docs/features/0001-create-short-url.md)–[`0003`](docs/features/0003-link-stats.md). Grown: copy [`0000-TEMPLATE.md`](docs/features/0000-TEMPLATE.md) → `0004-…`; update [`docs/features/README.md`](docs/features/README.md) index (Σ weights = 84, ≥ 4 grown, ≥ 2 event-coupled).
