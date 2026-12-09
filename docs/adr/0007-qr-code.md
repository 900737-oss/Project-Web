# ADR 0007: QR Code Generation

- **Status:** Accepted
- **Date:** 2026-12-03
- **Deciders:** Team H / feature card [0007](../features/0007-qr_code.md)

## Context

Feature 0007 requires QR code generation for shortened URLs. The original redirect endpoint, `GET /{hash}`, must continue returning **307**, even when `Accept: image/png` is supplied. QR generation therefore needs a dedicated endpoint.

The QR must encode the absolute public shortened URL returned by `POST /api/link`, not the original target. The ShortUrl model includes an optional `expiresAt` field, and link availability is checked through a read-only application port using an injected `Clock`. `LinkService.redirect()` cannot be reused to check link existence for QR requests because it publishes `ClickLoggedEvent`.

The feature has weight 8 and requires Level 2 asynchronous execution. It belongs to the existing links module and does not require a new event or Modulith module.

## Decision

1. Add `GET /api/link/{hash}/qr` returning PNG through HTTP content negotiation. Keep `GET /{hash}` unchanged as a 307 redirect, and preserve the existing `POST /api/link` creation response.

2. Use ZXing (`core` and `javase`) in a secondary adapter under `links/adapters/qr`. Define an application port `QrRenderer` and a use case in `links/application`, keeping ZXing and HTTP dependencies outside the application layer. The initial PNG size is 256 × 256 pixels.

3. Resolve the hash through a read-only application port, without invoking `RedirectShortUrl` or publishing click events. Add optional `expiresAt` to `ShortUrl` and its persistence representation, using an injected `Clock` to distinguish active and expired links. Unknown hashes return 404; deactivated or expired links return 410. Apply expiration checks to normal redirects as well. To keep the current redirect cache coherent, do not cache links with an expiration date; retain the existing cache behavior for non-expiring links.

4. Generate the PNG asynchronously using a bounded `ThreadPoolTaskExecutor`. The initial configuration is 2 workers, a queue capacity of 32 and a 3-second timeout per replica. Return a `CompletableFuture` through Spring MVC without blocking the servlet thread. Reject saturated submissions rather than using `CallerRunsPolicy`. Map saturation to 503, timeout to 504 and encoding failures to 500, using the project's Problem Detail format.

5. Use the same `PublicShortUrlBuilder` for creation and QR generation. Its public origin is configured through `urlshortener.public-base-url`, instead of being inferred from the incoming request. All application replicas must use the same public origin. The Docker Compose default is `http://localhost:8080`. Return `Cache-Control: no-store` for QR responses to avoid retaining images after deactivation or expiration. No separate QR image cache is introduced.

## Consequences

- QR generation remains inside `links`, without introducing a new module, event or broker dependency.
- Normal redirects continue recording clicks, while QR requests do not create click events or change analytics.
- Expiration becomes part of the link state and must remain consistent between persistence, redirects and cache behavior.
- The bounded executor limits concurrent and queued QR generation; excess requests are rejected rather than executed on the servlet thread.
- Asynchronous execution is non-durable: unfinished generation tasks may be lost if the application stops. This is sufficient for the required Level 2.
- Both replicas must use the same public URL origin.
- PNG generation is buffered because the selected image has a fixed, small size. Streaming can be considered for larger images.

## Alternatives considered

| Option | Why rejected |
| --- | --- |
| Reuse `RedirectShortUrl` to check the hash | Publishes `ClickLoggedEvent`, incorrectly recording a QR request as a click. |
| Generate QR synchronously | Does not demonstrate the required Level 2 asynchronous execution. |
| Use an unbounded executor or `CallerRunsPolicy` | Does not provide bounded resource usage and can execute generation on the servlet thread when saturated. |
| Cache expiring links without expiration information | Can serve a link after its expiration instant. Excluding expiring links from the redirect cache keeps the existing cache representation unchanged. |

## Evidence (defence)

- [x] [PNG endpoint](../../src/main/kotlin/es/unizar/urlshortener/links/adapters/web/QrCodeController.kt), [ZXing renderer](../../src/main/kotlin/es/unizar/urlshortener/links/adapters/qr/ZxingQrRenderer.kt) and [bounded executor](../../src/main/kotlin/es/unizar/urlshortener/links/adapters/qr/QrExecutorConfiguration.kt).
- [x] `./gradlew test --tests '*QrCode*Tests' --tests '*LinkServiceExpirationTests'` checks negotiation, asynchronous execution, errors, expiration and PNG decoding.

### Feature branch evidence (2026-12-05)

- [x] Implementation on branch `feature/0007-qr-code`: dedicated QR endpoint, ZXing adapter, bounded asynchronous executor, expiration checks and shared public URL builder.
- [x] The three downloaded PNG images were decoded using the project's ZXing verifier and all contained `http://localhost:8080/1000`.
- [x] The public short URL resolved through the host endpoint with HTTP 307 and the original target in `Location`.
- [x] PostgreSQL click count remained unchanged after requesting the three QR representations.
- [x] Final `./gradlew.bat check bootJar` and GitHub Actions CI run for the delivered commit.

### Related tests

| Test / script | What it proves |
| --- | --- |
| `QrCodeHttpTests` | HTTP contract, PNG response, content negotiation, errors and no click side effects. |
| `QrCodeServiceTests` | QR application service and link availability checks. |
| `QrCodeAsyncTests` | QR generation executes outside the servlet thread using the bounded executor. |
| `QrCodeTimeoutTests` | Generation timeout is mapped to HTTP 504. |
| `QrCodeEncodingFailureTests` | Encoding failure is mapped to HTTP 500. |
| `QrCodeExpirationTests` | Expired and deactivated links are rejected. |
| `QrCodeRendererTests` | ZXing generates decodable PNG images. |
| `scripts/test-qr-replicas.ps1` | PNG decoding and public redirect through app1, app2 and nginx. |
| `ModularityTests` | Module boundaries and hexagonal architecture remain valid. |
