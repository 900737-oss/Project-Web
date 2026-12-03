# Technical completion: features 0004, 0006 and 0008

Scope: Evaluation 3.1–3.4 and its 3.9 calculation rules. Sections 3.5–3.8 were explicitly excluded from this review. This is technical evidence for these three features, not a final project or individual mark. Features 0005 and 0007 have not been implemented by this change; the agreement denominator remains 84.

## Changes and reproducible evidence

- **Public URL:** nginx preserves the complete Host. Creation returns a Location identical to JSON.url, including the public port; opening that exact returned URL gives 307.
- **HTTP errors:** validation, authorization, missing/inactive links, missing stats, content negotiation and rejected WebSocket handshakes return application/problem+json with explicit type, title, status, detail and the actual request path in instance. Blank input is 400.
- **Preview deadline:** the complete download, including a stalled body, is cancelled after two seconds, with a 1 MB limit. Tests verify FAILED within the original 20-second contract, and preserve nonblocking creation/redirects.
- **0004 / Event-Based:** SSE sends the current preview and committed state changes over one connection, on both replicas and through nginx. No periodic database polling.
- **0006 / Call-Return:** link metadata uses a strong ETag and no-cache revalidation. Both replicas return 304 for an unchanged validator; deactivation immediately changes the validator and active state. Metadata reuses the coordinated Redis cache and does not create clicks.
- **0008 / Data Flow:** actual WebSocket 101 upgrade, bidirectional JSON commands, committed statistics/deactivation push, subscription cleanup and bounded resources. Both replicas receive updates through Redis notifications. Duplicate click IDs remain deduplicated.
- **Recovery:** the closed delivery infrastructure module retries incomplete click, preview and deactivation publications after RabbitMQ returns, without replaying HTTP requests or restarting the applications.
- **Architecture/gates:** package annotations are compiled, port contracts are marked, SEMI_STRICT and ApplicationModules.verify() remain enforced. The new asynchronous notifications do not hold transaction connections while completing a live notification publication. JaCoCo explicitly gates LINE >=60%.

## Commands

```bash
./gradlew check bootJar
docker compose up --build -d --wait --wait-timeout 240
docker compose --profile verify run --rm acceptance
docker compose --profile load run --rm k6
```

On Windows, use `gradlew.bat`. Docker must be available so the PostgreSQL and RabbitMQ integration tests run. The acceptance runner uses Python's standard library inside Compose, serves controlled target pages and checks app1, app2 and nginx. k6 now exits with a failure if any acceptance check fails.

## Recorded results

Final local execution on 30 November 2026:

- `gradlew.bat check bootJar`: **BUILD SUCCESSFUL**, 104 tests, zero failures/errors/skips; ktlint, detekt, all module checks and the explicit LINE gate pass. Final full run: 4 min 57 s.
- JaCoCo: **842/893 lines = 94.29%**. This is line coverage, not branch coverage.
- `docker compose up --build -d --wait --wait-timeout 240`: both application images build; Postgres, Redis, RabbitMQ, app1, app2 and nginx are running and healthy.
- Protocol acceptance: **57 checks passed**, including both replicas and nginx, complete HTTP/handshake errors, a stalled response body, SSE push, WebSocket upgrade/commands/push, and metadata conditional GET/invalidation.
- Final k6 run: **1,266 checks passed, zero failed**, 633 iterations, 5 VUs for 30 seconds; 42.01 HTTP requests/s, p95 request latency **33.93 ms**, 0% HTTP request failures. This is a whole-product load measurement, not evidence of linear scaling.
- Public URL regression: creation returned `http://localhost:8080/10nf` in both Location and JSON.url; requesting that exact URL returned 307 with the expected target.
- Artifact identity: **155/155 application class files match byte for byte** between the host-tested jar and Docker. Both replicas use the same Docker jar. **23 package-info.class** entries are present, including effective hexagonal package annotations. Jar ZIP hashes differ between host and Docker builds due to archive packaging; the application classes match exactly.

Machine-readable evidence and final logs are retained locally under `output/technical-completion-2026-11-30/`. The public URL/hash above is a recorded observation, not a hardcoded test requirement.

## Assessment boundaries

The specific instructor proposal for 0008 requires externalizing the existing ClickLoggedEvent; ADR 0008 records that interpretation instead of adding a renamed duplicate event. No new instructor approval is claimed.

The CI workflow now requires Docker, runs check and builds the jar, then builds the Compose product, executes the protocol acceptance runner and k6. This local work does not claim that remote CI has run on unpushed changes.

The existing feature evidence is historical. This document and the completion sections on the three cards describe the current changes. AI assistance for this completion is disclosed on the cards; human review of these new changes is pending.

See [ADR 0004](adr/0004-link-preview-broker.md), [ADR 0006](adr/0006-redis-redirect-cache.md) and [ADR 0008](adr/0008-click-logged-broker.md) for their respective alternatives, module ownership, limits and reconnection semantics. The shared recovery policy is recorded in ADR 0008 and referenced by the other two. Live notifications are snapshots, not a replayable event history; clients reconnect and resubscribe to resynchronize.
