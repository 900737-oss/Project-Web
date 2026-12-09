# Feature: QR Code Generation

## Decision

**Owner module**: `links` | **Event-coupled**: N (QR generation reads link availability and runs on a local executor)

Users request a 256 × 256 PNG from `GET /api/link/{hash}/qr`. The image encodes the public short URL from the creation response. The renderer runs asynchronously, and only the subsequent redirect records a click.

**Traps**: An unbounded renderer queue can exhaust a replica. Expired and deactivated hashes must be rejected, and both replicas need the same public origin.

**Technology hints**: ZXing, Spring MVC content negotiation, a bounded `ThreadPoolTaskExecutor` and an injected clock for expiration checks.

---

- **Weight:** 8
- **Event-coupled:** N
- **ADR:** [0007](../adr/0007-qr-code.md)

## Acceptance criteria

- [x] `GET /api/link/{hash}/qr` returns 200 with `Content-Type: image/png` for `Accept: image/png`. `QrCodeHttpTests`.
- [x] The same endpoint returns 200 with `Content-Type: image/png` for `Accept: image/*`. `QrCodeHttpTests`.
- [x] The same endpoint returns 200 with `Content-Type: image/png` for `Accept: */*`. `QrCodeHttpTests`.
- [x] The same endpoint also returns PNG when the client omits the `Accept` header. `QrCodeHttpTests`.
- [x] Unknown hashes return 404 Problem Detail and unsupported representations return 406 Problem Detail. In both cases the renderer remains idle. `QrCodeHttpTests`.
- [x] An expired or deactivated link returns 410 Problem Detail. Expiration takes effect at the exact `expiresAt` instant, and links with an expiration date bypass the redirect cache. Deactivated links return 410 even after a redirect has populated the cache. `QrCodeHttpTests`, `QrCodeExpirationTests`, `LinkServiceExpirationTests`.
- [x] The PNG from app1, app2 and nginx decodes to the public short URL in the `Location` header of `POST /api/link`. Resolving it returns 307 with the original target in `Location`. [Compose acceptance script](../../scripts/test-qr-replicas.ps1).
- [x] QR requests leave the click count unchanged. `GET /{hash}` still returns 307 with `Accept: image/png` and records a click while the QR renderer remains idle. `QrCodeHttpTests` and the Compose script.
- [x] Executor saturation, timeout and encoding failures return Problem Details with status 503, 504 and 500 respectively. `QrCodeAsyncTests`, `QrCodeTimeoutTests`, `QrCodeEncodingFailureTests`.

**Verification evidence**

**Level 2.** `QrCodeAsyncTests` verifies off-request-thread rendering and fills the executor to demonstrate bounded rejection. Each replica uses two workers and a queue of up to 32 jobs. Run `./gradlew test --tests '*QrCode*Tests'` and, with Compose ready, `pwsh -File scripts/test-qr-replicas.ps1` for PNG decoding on both replicas and through nginx.

On 2026-12-08, the Compose script decoded three PNGs to the same public URL, confirmed zero click rows from the QR requests and resolved the decoded URL with HTTP 307.

## Qualities

| Quality | Assessed | How to test |
| --- | --- | --- |
| Correctness | 5 | Run the QR HTTP and renderer tests and decode the Compose PNGs. |
| Scalability | 3.5 | Verify the asynchronous execution and saturation behavior in `QrCodeAsyncTests`. |
| Engineering | 1.5 | Run `./gradlew check` and review ADR 0007 and the AI disclosure. |

**Indicative total:** 10 / 10

## AI disclosure

- **Tools / skills:** ChatGPT, OpenAI Codex.
- **Used for:** Implementation guidance, code review, test design, and final documentation review.
- **Human-reviewed:** implementation, tests, Compose verification and feature/adr documentation.
