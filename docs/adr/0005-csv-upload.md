# ADR 0005: CSV upload

- **Status:** Proposed
- **Date:** 2026-12-05
- **Deciders:** Team H / feature card [0005](../features/0005-csv-upload.md)

## Context

Feature 0005 belongs to `links` and accepts a CSV containing URLs. The user receives a CSV response containing the original columns plus `shortUrl` and `status`. A rejected URL must affect its own row, not abort the remaining records. The CSV format must support RFC 4180 quoting, including commas and newlines inside fields.

`LinkService.create()` already trims and validates a URL, stores the `ShortUrl`, and publishes `ShortUrlCreatedEvent` and `LinkPreviewRequestedEvent` in its transaction. CSV must reuse the existing `CreateShortUrl` application port so each successful row keeps those behaviours. It must not duplicate link validation, persistence or event publication.

The feature has weight 13. The repository's level table assigns weight 13 to Level 3, which requires a new event type consumed through an in-process Modulith listener. `ShortUrlCreatedEvent` is still required for each successfully created row, but reusing that event alone does not satisfy the Level 3 requirement. Level 4 would require an external broker and a different asynchronous request/result contract; that is not the CSV response specified by the catalogue.

## Modules and events

| Role | Module | Responsibility |
| --- | --- | --- |
| CSV endpoint and row processing | `links` | Accepts the file, parses the CSV, invokes `CreateShortUrl` per row and produces the response CSV. |
| Existing link event | `links` | `LinkService.create()` publishes `ShortUrlCreatedEvent` for each created row (and retains `LinkPreviewRequestedEvent`). |
| New batch event owner / publisher | `links` | Publishes one `CsvUploadCompletedEvent` after a syntactically valid batch has been processed. |
| Batch metrics consumer | `analytics` | Consumes `CsvUploadCompletedEvent` with `@ApplicationModuleListener` and records upload-level counters. |

**New event:** `links.CsvUploadCompletedEvent` with an `uploadId`, total row count, created row count, rejected row count and occurrence time. It contains counters only, not the uploaded file or raw URL values.

**Delivery:** in-process Spring Modulith event delivery with `@ApplicationModuleListener`; no `@Externalized`, RabbitMQ exchange or per-row outbox is introduced for this feature.

## Decision

1. Expose `POST /api/link/csv`. Accept `multipart/form-data` with a file part named `file` and return `200 text/csv;charset=UTF-8` for a valid CSV. The input must contain one `url` column. Preserve all original columns, values and order, then append `shortUrl` and `status`.

2. Use Apache Commons CSV with RFC 4180 format for both reading and writing. Keep the library in the `links` CSV adapter; application code must not depend on Apache CSV types. Pin the selected stable library version in the Gradle version catalog when the dependency is added.

3. Parse and validate the complete CSV structure before creating the first link. Quoted commas, embedded newlines and escaped quotes are valid. A missing/empty file, missing or duplicate `url` header, duplicate headers, input columns colliding with `shortUrl` or `status`, inconsistent record width, malformed CSV or invalid text encoding are request-level errors and return the project's Problem Detail response. This avoids partial link creation when the file itself is structurally invalid.

4. Process data records in input order. For each row:
   - A blank `url` produces `BLANK_URL` and an empty `shortUrl`.
   - A URL rejected by the existing link validation produces `INVALID_URL` and an empty `shortUrl`.
   - A successfully created link produces `CREATED` and a `shortUrl` built from its returned hash.
   - Row-level URL rejection does not prevent later rows from being processed.

   The response writer preserves the original input cell values. Repeated URLs are separate records and are processed independently. The `status` values are part of the CSV contract, not HTTP status codes.

5. Invoke the existing `CreateShortUrl` port for each valid row. This keeps the per-link transaction and the existing `ShortUrlCreatedEvent` / `LinkPreviewRequestedEvent` publication in `LinkService.create()`. Do not call `LinkService` internals, write directly to link persistence, or publish `ShortUrlCreatedEvent` a second time from the CSV code. Use the existing `PublicShortUrlBuilder` so CSV output uses the same public origin as `POST /api/link` and QR generation.

6. Publish one new `CsvUploadCompletedEvent` after all rows of a syntactically valid upload have been processed. The event carries only `uploadId` and aggregate counters (`total`, `created`, `rejected`) plus its timestamp. `analytics` consumes it through `@ApplicationModuleListener` and stores a per-upload metrics record keyed uniquely by `uploadId`, making event redelivery idempotent. This is the new Level 3 event path; the existing per-row `ShortUrlCreatedEvent` remains unchanged.

7. Keep row creation synchronous in the HTTP request because the response contains the final short URL for every successful row. The analytics consumer of `CsvUploadCompletedEvent` is asynchronous and is not awaited by the controller. Do not send the rows through an outbox or RabbitMQ for this contract. Level 4 would require returning a job identifier and exposing a later result-retrieval contract, which is outside this feature's catalogue entry.

8. Do not change `POST /api/link`, `GET /{hash}`, QR generation, click logging or preview processing. CSV is an additional adapter and use case in `links`, not a replacement for existing link creation.

## Consequences

- CSV rows use the existing URL validation, link persistence and public URL configuration.
- Every successfully created row retains the existing `ShortUrlCreatedEvent` and preview side effect.
- URL-level failures appear in the output CSV while later records continue.
- Structural CSV errors fail the request before any short URL is created.
- The HTTP response waits for the row results but not for the batch metrics listener.
- `analytics` gains ownership of upload-level aggregate metrics; the unique `uploadId` makes repeated delivery safe, and no new Modulith module is required.
- The new event is in-process and satisfies the planned Level 3 path, not Level 4 cross-replica broker delivery.
- No fixed file-size, row-count or throughput limit is introduced by this ADR; any resource limit must be justified against the actual deployment configuration before implementation.

## Alternatives considered

| Option | Why rejected |
| --- | --- |
| Parse with `String.split(",")` | Does not support RFC 4180 quoting, embedded newlines or escaped quotes. |
| Reimplement URL validation or persist links from the CSV adapter | Duplicates `LinkService.create()` and risks losing its transactions and existing events. |
| Treat an invalid URL as a request-level HTTP error | Contradicts row-by-row processing; one bad URL must not abort the batch. |
| Use only `ShortUrlCreatedEvent` for Level 3 | The project level table explicitly requires a new event type for weight 13. |
| Add a separate `imports` Modulith module | Batch counters are analytics data; the existing `analytics` module can own them without adding another module boundary. |
| Send each row through RabbitMQ/outbox and wait for all results | This is not Level 4-safe and would block the HTTP response on asynchronous work. A true Level 4 design needs a job/result API, not this synchronous CSV response. |
| Return 202 and a job identifier | Changes the catalogue's upload-and-receive-CSV interaction and requires a separate result-retrieval contract. |

## Evidence (defence)

- [ ] Code / PR link
- [ ] Test or command that proves the decision (`./gradlew test`, k6, `docker compose …`)
- [ ] Diagram or Modulith doc snippet (`build/spring-modulith-docs/`) if structure changed