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

- **ADR:** [docs/adr/0005-csv-upload.md](../adr/0005-csv-upload.md)

### Acceptance criteria

#### Success

- [ ] `POST /api/link` with form `url=` still returns **201**, `Location`, and JSON `url` + `hash`
- [ ] Each short URL with status `CREATED` then redirects with `GET /{hash}` **307** and `Location` = that row's target
- [ ] `POST /api/link/csv` with one multipart CSV file and a `url` header returns **200** and `Content-Type: text/csv`
- [ ] The response keeps the input columns, in order, and appends `shortUrl` and `status`
- [ ] Every successfully created row still publishes `ShortUrlCreatedEvent`. In addition, a syntactically valid upload publishes exactly one new `CsvUploadCompletedEvent`
- [ ] A quoted comma or an embedded newline is one row, and its values come back in that row
- [ ] A blank or invalid row does not stop the next valid row. The rejected row has an empty `shortUrl` and a stable `status`

#### Rejection

- [ ] A missing file or a broken CSV returns **400** and stores no hash
- [ ] A file that has only the header returns **200**, the output header, and no data rows

#### Both replicas

- [ ] A short URL created by the upload returns **307** when the load balancer sends `GET /{hash}` to the other app

#### Events

- [ ] Each `CREATED` row is a stored short URL that redirects. The same upload does not create a second hash for a row already counted in that response

### Scale evidence

Expected architectural level: **Level 3 — in-process Modulith event** (weight 13).

- The CSV response includes the final short URL for each successful row, so row creation remains synchronous within the request and is performed through the existing `CreateShortUrl` port.
- To meet Level 3, the batch also publishes the new `CsvUploadCompletedEvent`; `analytics` consumes it with `@ApplicationModuleListener` and records per-upload counters. Reusing `ShortUrlCreatedEvent` alone does not meet Level 3.
- The batch-completion listener is not awaited by the HTTP response. This asynchronous event is for batch analytics; it does not move row creation to an outbox.
- This feature does **not** claim Level 4. An outbox-based, asynchronous row pipeline would require a job/result retrieval contract rather than blocking this CSV response on queued work.
- Run concurrent CSV batches against the Compose product and record input size, row count, valid/blank/invalid distribution, completion time, rows per second, created hashes and completion-event consumption. Report measured results; do not claim a throughput threshold that the catalogue does not specify.

### Qualities

Fill **Assessed** with the grade you claim; **How to test** must falsify that number if it failed.

| Quality | Assessed | How to test |
| --- | --- | --- |
| **Correctness** | 0 | Acceptance tests for this feature |
| **Scalability** | 0 | Scale evidence above. Not `ModularityTests`. |
| **Engineering** | 0 | Hard gates: AI disclosure + `./gradlew check`. Then ADR + `ModularityTests`: both → **1.5**, one → **0.75**. |

**Indicative total:** 0 / 10

### AI disclosure

- **Tools / skills:** …
- **Used for:** …
- **Human-reviewed:** …
- Or: **No AI assistance** was used for this feature.
