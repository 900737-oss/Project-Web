# ADR 0004: Link preview module and broker-backed fetch

- **Status:** Accepted
- **Date:** 2026-10-21
- **Revised:** 2026-12-01 — consolidate the preview protocol decisions implemented on 2026-11-30 in this feature's ADR.
- **Deciders:** Feature card [0004](../features/0004-link_preview_open_graph.md)

## Context

Feature 0004 stores an Open Graph preview for each short URL and serves it from `GET /api/preview/{hash}`. The hash and the target URL are owned by `links` and are announced with `ShortUrlCreatedEvent` after the short URL is committed. Preview data must not be read from `short_url`, and the fetch must not run on `POST /api/link` or on `GET /{hash}`.

The feature weight is 21, so the fetch has to cross JVM boundaries and survive a restart. RabbitMQ is part of the default Compose product stack. Both replicas share one Postgres database.

## Decision

1. Add a Modulith module `es.unizar.urlshortener.preview`. It keeps the seed hexagon (`SEMI_STRICT`, jMolecules stereotypes). The broker contract is the public `links.LinkPreviewRequestedEvent` type, with `hash`, `target`, and `eventId`; `preview` consumes it without importing `links` internals.
2. A listener in `preview` consumes `ShortUrlCreatedEvent` by importing only that type and inserts one `link_preview` row in `PENDING` state. A repeated creation event for the same hash does not insert a second row.
3. `links` publishes the new public `LinkPreviewRequestedEvent` with `hash`, `target`, and `eventId`. Modulith externalizes it to RabbitMQ after commit. A consumer in `preview`, running on whichever replica receives the message, ensures the pending row exists, fetches the target page, and updates it to `READY` or `FAILED`.
4. Download with JDK HttpClient (HTTPS and redirects), then parse with Jsoup. Bound the complete download to two seconds, including the response body, and cancel upstream before accepting more than 1 MB. Prefer `og:title`, `og:image`, and `og:url`; fall back to the document `<title>`. Wrap the call in a Resilience4j circuit breaker. Fetch failures make the row `FAILED`. A terminal row is not fetched again.
5. Leave `POST /api/link` and `GET /{hash}` unchanged. If RabbitMQ or the target site is unavailable, link creation still returns 201 and the preview row stays `PENDING` or becomes `FAILED`. `GET /api/preview/{hash}` reads only `link_preview`: 404 Problem Details when the hash is unknown, 200 with `status` when the row exists.
6. `docker compose up --build` builds the application JARs and starts RabbitMQ plus both application replicas with the Spring `broker` profile. Preview requests are processed asynchronously across replicas.
7. Expose `GET /api/preview/{hash}/events` as `text/event-stream`. Send the current persisted snapshot and subsequent committed state changes, then complete on READY/FAILED. Reconnection receives the current snapshot; this endpoint does not promise historical replay. SSE is this feature's Event-Based web protocol for Evaluation 3.4.
8. Publish `PreviewChangedEvent(hash)` in the public `preview` base package when state is saved. The owning web adapter handles it asynchronously after commit. In Compose, relay the hash through the preview Redis Pub/Sub channel so every replica can read its own `GetLinkPreview` primary port and notify its connected clients. Outside the docker profile, notify local clients without Redis. No timer polls preview storage.
9. Limit streams to 100 connections per replica and a 60-second lifetime, with keepalive comments every 15 seconds and cleanup on completion, timeout or error. nginx disables response buffering and uses a 75-second proxy read timeout, allowing comments to reach the client before that timeout. Redis carries live notifications rather than durable history; clients reconnect to resynchronize if a notification is missed. A Redis publish failure still permits a local notification.
10. Preserve the complete public Host, including its port, in nginx. HTTP errors include the five Problem Details members required by the project and the actual request path in `instance`, including `/events`. Module-specific mappings stay in their web adapters; shared HTTP infrastructure owns no module data. Blank creation input is rejected with 400 before any allocation or write.
11. Compile Java package annotations from `src/main/kotlin` and keep `ApplicationModules.verify()` plus `ensureHexagonal(SEMI_STRICT)`. Preview port DTOs, exceptions and enum contract types belong to `@Port`; `LinkPreviewService` is explicitly `@Application`. A regression test requires runtime package stereotypes. The JaCoCo gate explicitly measures LINE >=60%.
12. Recover incomplete `LinkPreviewRequestedEvent` publications through the shared `delivery` infrastructure. [ADR 0008, shared publication recovery](0008-click-logged-broker.md#shared-publication-recovery-features-0004-0006-and-0008) records the allowlist, minimum age and resubmission policy. Preview owns its state and fetch behavior; the transport module does not read preview persistence.

## Consequences

- The slow fetch is durable and can be completed by the replica that did not serve `POST /api/link`.
- `preview` never imports `links` internals. Both replicas see the row because they share Postgres.
- Local `bootRun` remains available without RabbitMQ. The default Compose stack includes RabbitMQ and processes preview requests asynchronously.
- The feature card name `LinkPreviewFetchedEvent` described the result. The durable message is the request, so the event that crosses the broker is `LinkPreviewRequestedEvent`.
- Clients can receive READY/FAILED over their existing SSE connection even when a different replica handled the fetch. Notification I/O runs after commit and asynchronously so the fetch transaction does not retain its connection while notifying clients or completing a notification publication.
- The HTTP request timeout is applied to a future that completes with the entire bounded body. A server that sends headers and then stalls cannot bypass that deadline.
- Runtime package metadata makes hexagonal checks effective without relaxing their verification depth. The actual contract types are marked rather than treating an application service as a port.
- A clean checkout of `HEAD` was built and started in an isolated Compose project with a fresh Postgres volume on 2026-11-24. Both application replicas reached healthy status, and `scripts/test-preview-replicas.ps1` verified identical preview JSON from each.

## Alternatives considered

| Option | Why rejected |
| --- | --- |
| Fetch inside `POST /api/link` before returning 201 | The client waits on the target site, a remote failure blocks creation, and HTTP leaves the `links` module. |
| Fetch inside the in-process `ShortUrlCreatedEvent` listener | The work dies with the JVM that handled creation. Weight 21 requires a broker. |
| Publish `LinkPreviewFetchedEvent` only after a local fetch | The durable message would be the result, so the download would still be tied to one replica. |
| Read `short_url` from `preview` | Cross-module access to another module's table. The creation event already carries `hash` and `target`. |
| Poll JSON and label the endpoint as streaming | Polling does not deliver server-initiated web notifications over the open connection. |
| Notify only the replica that consumed the fetch request | SSE clients may be connected to the other replica or through the load balancer. |
| Keep `BodyHandlers.ofInputStream()` and rely only on the request-header timeout | A later blocking body read could exceed the complete-download deadline. |
| Remove package annotations or relax SEMI_STRICT | This would hide dependency violations instead of validating the effective hexagon. |

## Module diagram (Modulith)

Generated by `ModularityTests` → `Documenter.writeDocumentation()` into `build/spring-modulith-docs/`. The checked-in copies below describe the original feature before the live adapters and shared `delivery` infrastructure; regenerate the current view for the defence:

- [diagrams/0004-module-preview.puml](diagrams/0004-module-preview.puml) — Preview listens to Links
- [diagrams/0004-components.puml](diagrams/0004-components.puml) — all four modules
- [diagrams/0004-module-preview.adoc](diagrams/0004-module-preview.adoc) — base package `es.unizar.urlshortener.preview`; listens to `ShortUrlCreatedEvent` (async)

Regenerate: `./gradlew test --tests es.unizar.urlshortener.ModularityTests`

```mermaid
flowchart LR
  links["links"]
  preview["preview"]
  rabbit["RabbitMQ<br/>preview.requested"]
  links -->|"ShortUrlCreatedEvent<br/>(in-process)"| preview
  links -->|"LinkPreviewRequestedEvent<br/>(@Externalized after commit)"| rabbit
  rabbit -->|"@RabbitListener"| preview
```

`preview` depends on `links` only through public event types. It does not import `links` internals. `LinkPreviewRequestedEvent` is published by `links`, externalized through RabbitMQ, and consumed by `preview`.

## Evidence (defence)

- [x] Code on branch `feature/0004-link-preview` (module `preview`, cross-module event from `links`, ADR 0004, Compose broker wiring).
- [x] `./gradlew test --tests es.unizar.urlshortener.preview.*` including `LinkPreviewBrokerTests`; from a clean checkout, `docker compose up --build -d` built the application images and RabbitMQ plus both replicas reached healthy status on 2026-11-24.
- [x] Modulith docs: `ModularityTests` writes `build/spring-modulith-docs/`; defence copies under [diagrams/](diagrams/) (`0004-module-preview.puml`, `0004-components.puml`, `0004-module-preview.adoc`).

### Completion verified on 2026-11-30

- `OpenGraphClientTests` exercises a server that sends headers and stalls its body, cancellation, size limits and parser behavior. `LinkPreviewBrokerTests` preserves the nonblocking creation/redirect and durable fetch path.
- `RealtimeTransportTests` receives PENDING and READY over one actual SSE connection; `scripts/verify_protocols.py` verifies streams on app1, app2 and nginx, complete errors and the stalled-body deadline.
- `ClickBrokerDowntimeTests` also verifies recovery of a preview created during broker downtime, without restarting or replaying requests. `HttpContractTests` verifies error members and the actual request path.
- `./gradlew check bootJar`, `docker compose up --build -d --wait`, `docker compose --profile verify run --rm acceptance` and k6 passed locally. Product-wide counts and scope are recorded in [technical validation](../technical-validation-2026-11-30.md); the remote CI for unpushed changes is not claimed to have run.
