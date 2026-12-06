

# Feature: CSV Upload

## Decision

**Owner module**: `links` | **Event-coupled**: Y  (each row emits `ShortUrlCreatedEvent`)

Enables batch URL shortening: users upload a CSV of URLs and receive a CSV of shortened URLs.
Each row is processed individually; a single failure does not abort the batch. The response is a
CSV with the same columns plus shortUrl and status.

**Traps**: RFC 4180 edge cases (quoted commas, embedded newlines); row-level vs request
level error handling. Claiming Level 3 (weight 13) requires a new event of your own; re-emitting
ShortUrlCreatedEvent does not count.

**Technology hints**: Apache Commons CSV or OpenCSV; multipart/form-data.

---

- **Weight:** 13
- **Event-coupled:** Y

---

## Later (after the 2 October agreement)

- **ADR:** [0005](../adr/0005-csv-upload.md)

### Acceptance criteria

Team catalogue criteria and the implementation checks for this feature:

#### Success

- [ ] A valid CSV uploaded as multipart field `file` to `POST /api/link/csv` returns **200** with `text/csv;charset=UTF-8`. — `CsvUploadHttpTests`.
- [ ] The response preserves the original headers, values and row order, and appends `shortUrl` and `status`. — `CsvUploadHttpTests`, `CsvWriterTests`.
- [ ] RFC 4180 cases such as quoted commas, escaped quotes and embedded newlines are parsed and written correctly. — `CsvParserTests`, `CsvWriterTests`.
- [ ] A valid URL creates a short link through the normal `CreateShortUrl` flow and returns its public short URL with status `CREATED`. — `CsvUploadServiceTests`.
- [ ] A blank URL returns `BLANK_URL`; an invalid URL returns `INVALID_URL`. Neither case stops processing of subsequent rows. — `CsvUploadServiceTests`.
- [ ] Repeated URLs are processed as independent rows rather than being silently deduplicated. — `CsvUploadServiceTests`.
- [ ] A structurally valid CSV containing only its header returns a valid CSV response with zero data rows and zero counters.

#### Rejection

- [ ] Structural errors return **400** before any link is created: empty or missing file, missing or duplicated `url` header, duplicate headers, reserved `shortUrl` or `status` headers, incorrect row width, malformed CSV or invalid encoding. — `CsvUploadHttpTests`, `CsvParserTests`.
- [ ] A structural error does not publish `CsvUploadCompletedEvent` or create a partial batch of links. — `CsvUploadHttpTests`, `CsvUploadEventPublicationTests`.
- [ ] An unsupported request content type returns **415**. — `CsvUploadHttpTests`.
- [ ] An unacceptable response media type returns **406**. — `CsvUploadHttpTests`.
- [ ] A row-level invalid URL does not turn an otherwise valid upload into a request-level **400**. The other rows are still processed. — `CsvUploadServiceTests`.

#### Both replicas

- [ ] A CSV uploaded directly to app1 produces short URLs that resolve through app2, and vice versa. Redirects return **307** with the original target in `Location`. — `scripts/test-csv-replicas.ps1`.
- [ ] Uploading through nginx produces the same CSV contract and the generated links are usable through the public load-balancer URL. — `scripts/test-csv-replicas.ps1`.
- [ ] The upload statistics are persisted in the shared PostgreSQL database and remain visible regardless of which replica handled the upload. — `CsvUploadStatsPersistenceTests`, `scripts/test-csv-replicas.ps1`.

#### Events

- [ ] Each successfully created row continues publishing the existing `ShortUrlCreatedEvent` and `LinkPreviewRequestedEvent`.
- [ ] Exactly one `CsvUploadCompletedEvent` is published after each structurally valid upload, containing the correct `uploadId`, `total`, `created` and `rejected` counters. — `CsvUploadEventPublicationTests`.
- [ ] `analytics` consumes the event through `@ApplicationModuleListener` and stores one statistics record per `uploadId`. — `CsvUploadEventTests`, `CsvUploadStatsServiceTests`.
- [ ] The HTTP response does not wait for the asynchronous analytics listener to finish. — `CsvUploadAsyncHttpTests`.
- [ ] Re-delivering the same event does not create duplicate upload statistics. A conflicting event for an existing `uploadId` does not silently overwrite the stored data. — `CsvUploadEventRedeliveryTests`, `CsvUploadEventRedeliveryPostgresTests`.

### Scale evidence

Expected architectural level: **Level 3 — event-coupled asynchronous processing**.

- [ ] The CSV request returns the results of its rows synchronously, while aggregate upload statistics are processed asynchronously by the `analytics` listener.
- [ ] One batch event is published per structurally valid upload; analytics persistence is idempotent on `uploadId`.
- [ ] Measure concurrent uploads with different batch sizes. Record the number of concurrent requests, rows per upload, total rows, elapsed time, throughput and failures.
- [ ] Record the observed results and the test environment here. Do not claim a scalability grade from `ModularityTests` or from the existence of an asynchronous listener alone.

### Verification commands

- `./gradlew test --tests '*Csv*Tests'`: CSV parsing, writing, HTTP contract, row processing, events, analytics persistence, asynchronous handling and redelivery tests.
- `./gradlew check`: ktlint, static analysis, tests, coverage and module-boundary checks.
- `docker compose up --build -d --wait`: start the product with PostgreSQL, Redis, RabbitMQ, app1, app2 and nginx.
- `pwsh -File scripts/test-csv-replicas.ps1`: Compose cross-replica CSV acceptance, once the script has been added.
- `pwsh -File scripts/test-qr-replicas.ps1`: QR regression.
- `pwsh -File scripts/test-async-click-ingestion.ps1`: click-ingestion regression.
- `pwsh -File scripts/test-preview-replicas.ps1`: preview regression.

### Verification evidence

Pending execution. Record the actual commands, results, dates and relevant evidence here. Do not mark the acceptance criteria or quality grades as passed until the corresponding checks have been run.

### Qualities

Fill **Assessed** with the grade you claim; **How to test** must falsify that number if it failed.

| Quality | Assessed | How to test |
| --- | --- | --- |
| **Correctness** | 0 \| 5 | Acceptance tests for this feature |
| **Scalability** | 0–3.5 | Scale evidence above. Not `ModularityTests`. |
| **Engineering** | 0 \| 0.75 \| 1.5 | Hard gates: AI disclosure + `./gradlew check`. Then ADR + `ModularityTests`: both → **1.5**, one → **0.75**. |

**Indicative total:** _ / 10

### AI disclosure

- **Tools / skills:** ChatGPT.
- **Used for:** repository analysis, architectural discussion, implementation guidance, test design and debugging, and drafting/reviewing the ADR and feature documentation.
- **Human-reviewed:** to be completed by the team after reviewing the implementation, tests, verification results and final documentation.

