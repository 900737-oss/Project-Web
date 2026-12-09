# ADR 0004: Link preview module and broker-backed fetch

- **Status:** Accepted
- **Date:** 2026-10-21
- **Deciders:** Feature card [0004](../features/0004-link_preview_open_graph.md)

## Context

Feature 0004 stores an Open Graph preview for each short URL and serves it from `GET /api/preview/{hash}`. The hash and the target URL are owned by `links` and are announced with `ShortUrlCreatedEvent` after the short URL is committed. Preview data must not be read from `short_url`, and the fetch must not run on `POST /api/link` or on `GET /{hash}`.

The feature weight is 21, so the fetch has to cross JVM boundaries and survive a restart. RabbitMQ is part of the default Compose product stack. Both replicas share one Postgres database.

## Decision

1. Add a Modulith module `es.unizar.urlshortener.preview`. It keeps the seed hexagon (`SEMI_STRICT`, jMolecules stereotypes). The broker contract is the public `links.LinkPreviewRequestedEvent` type, with `hash`, `target`, and `eventId`; `preview` consumes it without importing `links` internals.
2. A listener in `preview` consumes `ShortUrlCreatedEvent` by importing only that type and inserts one `link_preview` row in `PENDING` state. A repeated creation event for the same hash does not insert a second row.
3. `links` publishes the new public `LinkPreviewRequestedEvent` with `hash`, `target`, and `eventId`. Modulith externalizes it to RabbitMQ after commit. A consumer in `preview`, running on whichever replica receives the message, ensures the pending row exists, fetches the target page, and updates it to `READY` or `FAILED`.
4. Fetch with Jsoup (HTTPS, redirects, timeout, maximum body size). Prefer `og:title`, `og:image`, and `og:url`; fall back to the document `<title>`. Wrap the call in a Resilience4j circuit breaker. After repeated failures the row becomes `FAILED`. An already `READY` row is not fetched again.
5. Leave `POST /api/link` and `GET /{hash}` unchanged. If RabbitMQ or the target site is unavailable, link creation still returns 201 and the preview row stays `PENDING` or becomes `FAILED`. `GET /api/preview/{hash}` reads only `link_preview`: 404 Problem Details when the hash is unknown, 200 with `status` when the row exists.
6. `docker compose up --build` builds the application JARs and starts RabbitMQ plus both application replicas with the Spring `broker` profile. Preview requests are processed asynchronously across replicas.

## Consequences

- The slow fetch is durable and can be completed by the replica that did not serve `POST /api/link`.
- `preview` never imports `links` internals. Both replicas see the row because they share Postgres.
- Local `bootRun` remains available without RabbitMQ. The default Compose stack includes RabbitMQ and processes preview requests asynchronously.

## Alternatives considered

| Option | Why rejected |
| --- | --- |
| Fetch inside `POST /api/link` before returning 201 | The client waits on the target site, a remote failure blocks creation, and HTTP leaves the `links` module. |
| Fetch inside the in-process `ShortUrlCreatedEvent` listener | The work dies with the JVM that handled creation. Weight 21 requires a broker. |
| Publish `LinkPreviewFetchedEvent` only after a local fetch | The durable message would be the result, so the download would still be tied to one replica. |
| Read `short_url` from `preview` | Cross-module access to another module's table. The creation event already carries `hash` and `target`. |

## Evidence (defence)

- [x] Code on branch `feature/0004-link-preview` (module `preview`, cross-module event from `links`, ADR 0004, Compose broker wiring).
- [x] [Published request](../../src/main/kotlin/es/unizar/urlshortener/links/LinkPreviewRequestedEvent.kt), [RabbitMQ consumer](../../src/main/kotlin/es/unizar/urlshortener/preview/adapters/events/LinkPreviewRequestedConsumer.kt) and [preview service](../../src/main/kotlin/es/unizar/urlshortener/preview/application/LinkPreviewService.kt).
- [x] `./gradlew test --tests '*LinkPreviewBrokerTests'` exercises the broker-backed fetch. With Compose ready, `pwsh -File scripts/test-preview-replicas.ps1` compares preview state on both replicas.
- [x] [Module diagram (Modulith)](#module-diagram-modulith) and generated documentation for the defence.

### Module diagram (Modulith)

`ModularityTests` generates the diagrams and module documentation in `build/spring-modulith-docs/` through `Documenter.writeDocumentation()`.

- [0004-module-preview.puml](diagrams/0004-module-preview.puml) documents the dependency of `preview` on `links`.
- [0004-components.puml](diagrams/0004-components.puml) shows all four Modulith modules.
- [0004-module-preview.adoc](diagrams/0004-module-preview.adoc) lists the `preview` base package and its asynchronous listener for `ShortUrlCreatedEvent`.

Regenerate the documentation with `./gradlew test --tests es.unizar.urlshortener.ModularityTests`.

```mermaid
flowchart LR
  links["links"]
  preview["preview"]
  rabbit["RabbitMQ<br/>preview.requested"]
  links -->|"ShortUrlCreatedEvent<br/>(in-process)"| preview
  links -->|"LinkPreviewRequestedEvent<br/>(@Externalized after commit)"| rabbit
  rabbit -->|"@RabbitListener"| preview
```

`preview` depends on `links` through its public event types. `links` publishes `LinkPreviewRequestedEvent` and `preview` consumes it through RabbitMQ.
