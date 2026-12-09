# Feature: CSV Upload

## Decision

**Owner module**: `links` | **Event-coupled**: Y (`links` publishes `CsvUploadCompletedEvent` and `analytics` stores the batch summary)

Enables batch URL shortening: users upload a CSV of URLs and receive a CSV of shortened URLs.
Each row is processed individually; a single failure does not abort the batch. The response is a
CSV with the same columns plus shortUrl and status.
The input requires a `url` column, and `analytics` records the aggregate counters asynchronously.

**Traps**: RFC 4180 edge cases (quoted commas, embedded newlines); row-level vs request
level error handling. Claiming Level 3 (weight 13) requires a new event of your own; re-emitting
ShortUrlCreatedEvent does not count.

**Technology hints**: Apache Commons CSV with RFC 4180, multipart/form-data, `CreateShortUrl` and Spring Modulith `@ApplicationModuleListener`.

---

- **Weight:** 13
- **Event-coupled:** Y
- **ADR:** [0005](../adr/0005-csv-upload.md)

## Acceptance criteria

- [x] A valid CSV uploaded as multipart field `file` to `POST /api/link/csv` returns **200** with `text/csv;charset=UTF-8`. `CsvUploadHttpTests`.
- [x] The response preserves the original headers, values and row order and appends `shortUrl` and `status`. `CsvUploadHttpTests`, `CsvWriterTests`.
- [x] RFC 4180 cases such as quoted commas, escaped quotes and embedded newlines are parsed and written correctly. `CsvUploadHttpTests`, `CsvParserTests`, `CsvWriterTests`.
- [x] A valid URL creates a short link through the normal `CreateShortUrl` flow and returns its public short URL with status `CREATED`. `CsvUploadServiceTests`.
- [x] A blank URL returns `BLANK_URL` and an invalid URL returns `INVALID_URL`. The upload continues processing subsequent rows and returns their results. `CsvUploadServiceTests`, `CsvUploadHttpTests`.
- [x] Repeated URLs are processed as independent rows. `CsvUploadServiceTests`.
- [x] A structurally valid, header-only CSV returns the expanded header with zero data rows and publishes zero aggregate counters. `CsvUploadHttpTests`, `CsvUploadEventPublicationTests`.
- [x] Structural errors return 400 Problem Detail before creating any links or publishing `CsvUploadCompletedEvent`. This covers an empty or missing file, a missing or duplicated `url` header, duplicate headers, reserved `shortUrl` or `status` headers, incorrect row width, malformed CSV and invalid encoding. `CsvUploadHttpTests`, `CsvParserTests`, `CsvUploadEventPublicationTests`.
- [x] An unsupported request content type returns 415. An unacceptable response media type returns 406. `CsvUploadHttpTests`.
- [x] A CSV uploaded to app1 produces URLs that redirect through app2, and vice versa. Redirects return 307 with the original target in `Location`. [Compose acceptance script](../../scripts/test-csv-replicas.ps1).
- [x] Uploads through nginx return the same CSV contract. The generated public URLs resolve through the load balancer. See `Verification evidence` below.
- [x] The completion summaries are persisted in the PostgreSQL database shared by both replicas. `CsvUploadStatsPersistenceTests` and the Compose CSV acceptance script.
- [x] Each successfully stored row publishes `ShortUrlCreatedEvent` and `LinkPreviewRequestedEvent`. `CsvUploadEventPublicationTests`.
- [x] Each structurally valid upload publishes exactly one `CsvUploadCompletedEvent` with `uploadId`, `total`, `created`, `rejected` and `occurredAt`. `CsvUploadEventPublicationTests`.
- [x] `analytics` consumes the event through `@ApplicationModuleListener` and stores one record per `uploadId`. `CsvUploadEventTests`, `CsvUploadStatsServiceTests`.
- [x] The HTTP response can complete while the asynchronous analytics listener is blocked. `CsvUploadAsyncHttpTests`.
- [x] Redelivery keeps a single record, and a conflicting event for the same `uploadId` fails without overwriting the stored data. `CsvUploadEventRedeliveryTests`, `CsvUploadEventRedeliveryPostgresTests`.

**Verification commands**

- `./gradlew test --tests '*Csv*Tests'` covers CSV parsing, writing, the HTTP contract, row outcomes, async delivery, persistence and redelivery.
- `./gradlew check` runs lint, static analysis, tests, coverage and module-boundary checks.
- `docker compose up --build -d --wait` starts PostgreSQL, Redis, RabbitMQ, both app replicas and nginx.
- `pwsh -File scripts/test-csv-replicas.ps1` verifies cross-replica CSV acceptance and the persisted summaries.
- `curl -F 'file=@urls.csv' -H 'Accept: text/csv' http://localhost:8080/api/link/csv` verifies multipart upload through nginx using a CSV with a `url` column.
- `pwsh -File scripts/test-qr-replicas.ps1`, `pwsh -File scripts/test-async-click-ingestion.ps1` and `pwsh -File scripts/test-preview-replicas.ps1` run the Compose regression checks for the other routes.

**Verification evidence**

For Level 3, `CsvUploadAsyncHttpTests` holds the in-process Modulith listener in `analytics` and verifies that the HTTP response with the row results completes before the listener is released.

On 2026-12-08, all 57 CSV tests passed as part of the Gradle QA run. The Compose script verified redirects in both directions between replicas and through nginx. PostgreSQL contained the two expected batch summaries.

On 2026-12-09, an isolated Compose stack with two application replicas handled concurrent multipart uploads through nginx using the verified application images.

- Two uploads of 10 rows each created 20 links in 2.621 seconds (7.6 rows/s), with zero failed uploads.
- Two uploads of 50 rows each created 100 links in 3.619 seconds (27.6 rows/s), with zero failed uploads.

All four uploads returned HTTP 200 with UTF-8 CSV, preserved the input columns and row order, and returned `CREATED` for every submitted row. The first and last generated URL in each response returned HTTP 307 through nginx with the original target in `Location`.

## Qualities

| Quality | Assessed | How to test |
| --- | --- | --- |
| Correctness | 5 | Run the CSV test suite and the Compose CSV acceptance script. |
| Scalability | 3.5 | Check the independent completion event and the HTTP response while the analytics listener is blocked. |
| Engineering | 1.5 | Run `./gradlew check` and review ADR 0005 and the AI disclosure. |

**Indicative total:** 10 / 10

## AI disclosure

- **Tools / skills:** ChatGPT, OpenAI Codex.
- **Used for:** Architecture and implementation guidance, test design, failure diagnosis, and review of the final feature card and ADR.
- **Human-reviewed:** The original implementation and commands were reviewed by the feature owner.
