# ADR 0005: CSV upload

- **Status:** Accepted
- **Date:** 2026-12-05
- **Deciders:** Team H / feature card [0005](../features/0005-csv-upload.md)

## Context

Feature 0005 belongs to `links` and accepts CSV files containing URLs to shorten. The user uploads a CSV and receives a CSV response with the same original columns plus `shortUrl` and `status`. A rejected URL must not abort the remaining records. The format must follow RFC 4180.

The existing link creation flow already trims, validates and stores URLs, and publishes `ShortUrlCreatedEvent` and `LinkPreviewRequestedEvent`. CSV processing must reuse the existing `CreateShortUrl` use case rather than implement a second link-creation path.

The feature has weight 13. To meet Level 3, it needs its own batch event consumed through an in-process Modulith listener. `ShortUrlCreatedEvent` alone is not enough because it represents individual link creation, not the result of a complete upload. Level 4 and external broker delivery would introduce a different asynchronous request/result contract, which is outside this feature.

### Modules and event

| Role | Module | Responsibility |
| --- | --- | --- |
| HTTP endpoint and row processing | `links` | Receives the CSV, validates its structure, processes rows in order and builds the response. |
| Event owner / publisher | `links` | Owns and publishes `CsvUploadCompletedEvent` once after a structurally valid upload has been processed. |
| Stats consumer | `analytics` | Consumes `CsvUploadCompletedEvent` through `@ApplicationModuleListener` and stores one upload statistics record per `uploadId`. |

**Event:** new `links.CsvUploadCompletedEvent` (`uploadId`, `total`, `created`, `rejected`, `occurredAt`). It contains aggregate counts only, not the contents of the uploaded file.

**Delivery:** in-process Spring Modulith listener using `@ApplicationModuleListener`. No `@Externalized`, RabbitMQ queue or per-row outbox is introduced for this event.

**CSV library:** Apache Commons CSV, used by the `links` adapters for RFC 4180 parsing and writing.

## Decision

1. Add `POST /api/link/csv`, accepting a multipart request with a file part named `file`. A successful upload returns **200** with `text/csv;charset=UTF-8`. The response preserves the input columns and appends `shortUrl` and `status`.

2. Use Apache Commons CSV for both reading and writing. Do not split CSV records manually: quoted commas, escaped quotes and embedded newlines must be handled according to RFC 4180.

3. Parse and validate the complete CSV structure before creating the first link. Structural errors are request-level errors and return **400** without creating any links. These include an empty or missing file, a missing or duplicated `url` header, duplicated headers, reserved output headers (`shortUrl` or `status`), records with an incorrect number of columns, malformed CSV and invalid encoding.

4. Process valid data rows in their original order:
   - Blank URL → `BLANK_URL`.
   - URL rejected by the existing link validation → `INVALID_URL`.
   - Successfully created link → `CREATED`, with its public short URL in `shortUrl`.

   A row-level URL failure does not stop the rest of the batch. The original input values are preserved. Repeated URLs are processed as separate rows.

5. Reuse `CreateShortUrl` for each non-blank URL. This keeps CSV creation consistent with the normal link creation flow, including its validation, persistence and existing events. Build the returned public URL with the existing `PublicShortUrlBuilder`.

6. After processing a structurally valid upload, publish exactly one `CsvUploadCompletedEvent`. Its counters describe the data rows: `total` is the number of data rows, `created` the number of successfully created links and `rejected` the number of rejected rows. Therefore, `total = created + rejected`. A valid upload with only a header has zero data rows and zero counters. The `analytics` consumer stores one statistics record per `uploadId`; repeated delivery of the same event must be idempotent.

7. Row creation remains synchronous so the CSV response contains the result of each row. Processing the batch event in `analytics` is asynchronous and is not awaited by the HTTP request. This is an in-process Modulith event flow, not a RabbitMQ-backed Level 4 implementation.

8. Do not change the existing create, redirect, QR, click-ingestion or preview contracts as part of this feature.

## Consequences

- CSV uploads reuse the normal link creation path. Successfully created rows continue publishing the existing `ShortUrlCreatedEvent` and `LinkPreviewRequestedEvent`.
- The new batch event belongs to `links`; aggregate upload statistics belong to `analytics`. No new Modulith module is required.
- Upload statistics are separate from the existing per-hash `LinkStats`.
- The HTTP response contains the outcome of every row, while analytics processes the aggregate event asynchronously.
- Idempotency is required because the analytics listener may receive an event more than once. The same `uploadId` and counters must not create another statistics record; a conflicting payload for an existing `uploadId` must not silently overwrite it.
- The feature uses in-process Modulith event delivery. It does not claim broker-backed delivery or Level 4.
- No fixed file-size or row-count limit is introduced by this decision. CSV processing follows the server's multipart limits.

## Alternatives considered

| Option | Why rejected |
| --- | --- |
| Split records manually using commas | Breaks RFC 4180 cases such as quoted commas, escaped quotes and embedded newlines. |
| Reimplement link validation and persistence in the CSV service | Duplicates the existing link creation rules and risks different behaviour from `POST /api/link`. |
| Abort the complete upload when one URL is invalid | Conflicts with the requirement to process rows independently. |
| Use only `ShortUrlCreatedEvent` for upload statistics | It represents individual link creation and does not provide one aggregate result per upload. |
| Add a new import Modulith module | The endpoint and row processing belong to `links`; the aggregate counters belong to the existing `analytics` module. |
| Externalize the batch event through RabbitMQ | The feature requires Level 3 in-process event handling, not the separate Level 4 broker-backed request/result flow. |
| Return `202 Accepted` and process the complete CSV as a background job | Would change the required synchronous CSV response, which must contain each row's result. |

## Evidence (defence)

- [x] Implementation of the CSV endpoint, parser, writer and row-processing service on the feature branch.
- [x] `CsvUploadCompletedEvent` is published once per structurally valid upload and consumed by `analytics`.
- [x] CSV tests pass, including structural errors, row-level rejections, asynchronous handling and event redelivery.
- [x] PostgreSQL persistence and idempotency tests pass.
- [x] Compose cross-replica acceptance passes using `scripts/test-csv-replicas.ps1`.
- [x] `./gradlew check` passes, including `ModularityTests` and the hexagonal architecture checks.
- [x] [Multipart controller](../../src/main/kotlin/es/unizar/urlshortener/links/adapters/web/CsvUploadController.kt), [batch event](../../src/main/kotlin/es/unizar/urlshortener/links/CsvUploadCompletedEvent.kt) and [analytics listener](../../src/main/kotlin/es/unizar/urlshortener/analytics/adapters/events/CsvUploadCompletedListener.kt).
- [x] Module event flow, also recorded in the analytics module report generated by `ModularityTests`.

```mermaid
flowchart LR
  links -->|"CsvUploadCompletedEvent via Modulith"| analytics
  analytics -->|"one summary per uploadId"| PostgreSQL
```

### Related tests

| Test / script | What it proves for this ADR |
| --- | --- |
| `CsvParserTests` | RFC 4180 parsing, input headers, row structure and malformed CSV handling. |
| `CsvWriterTests` | CSV response generation, output columns and preservation of row values. |
| `CsvUploadHttpTests` | Multipart endpoint, response content type and request-level error handling. |
| `CsvUploadServiceTests` | Ordered row processing, statuses and continued processing after a rejected URL. |
| `CsvUploadEventPublicationTests` | Publication of one batch event with the expected aggregate counters. |
| `CsvUploadEventTests` | Consumption of the batch event by the analytics module. |
| `CsvUploadStatsServiceTests` | Statistics validation and idempotent handling by `uploadId`. |
| `CsvUploadStatsPersistenceTests` | Persistence of upload statistics. |
| `CsvUploadAsyncHttpTests` | The HTTP response does not wait for the asynchronous analytics listener. |
| `CsvUploadEventRedeliveryTests` | Repeated event delivery does not duplicate upload statistics. |
| `CsvUploadEventRedeliveryPostgresTests` | Redelivery/idempotency against PostgreSQL. |
| `scripts/test-csv-replicas.ps1` | Compose acceptance across app1, app2 and nginx, including cross-replica redirects. |
| `ModularityTests` | Module boundaries and hexagonal architecture remain valid. |
