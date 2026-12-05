# Feature: QR Code Generation

## Decision (required by 2 October)

**Owner module**: `links` | **Event-coupled**: N

Generates a QR code PNG (or SVG) for any shortened URL on demand via content negotiation (Accept: image/png). Optionally embedded as a Base64 field in the creation response.

**Traps**: large QR payloads generated synchronously on every redirect poll; content negotiation conflicts with other features that extend the creation response; image format mismatch between on-the-fly generation and cached responses.

**Technology hints**: ZXing (core + javase); @RequestMapping(produces = "image/png");
Spring StreamingResponseBody for large images.

---

- **Weight:** 8
- **Event-coupled:** N

---

## Later (after the 2 October agreement)

- **ADR:** [docs/adr/0007-qr-code.md](../adr/0007-qr-code.md)


### Acceptance criteria

#### Success

- [x] `GET /api/link/{hash}/qr` with `Accept: image/png` returns **200** and `Content-Type: image/png`.
- [x] `GET /api/link/{hash}/qr` with `Accept: image/*` returns **200** and `Content-Type: image/png`.
- [x] `GET /api/link/{hash}/qr` with `Accept: */*` returns **200** and `Content-Type: image/png`.
- [x] `GET /api/link/{hash}/qr` without an `Accept` header returns **200** and `Content-Type: image/png`.
- [x] The PNG decodes to the exact absolute short URL returned by the `Location` header of `POST /api/link`, not the original target. — `scripts/test-qr-replicas.ps1`, `verifyQrPng`.
- [x] The decoded short URL resolves through the public endpoint to **307** with `Location` equal to the original target. — `scripts/test-qr-replicas.ps1`.

#### Rejection

- [x] An unknown hash returns **404** Problem Detail without generating an image.
- [x] An unsupported `Accept` returns **406** Problem Detail without generating an image.
- [x] An expired or deactivated hash returns **410** Problem Detail without generating an image.

#### Both replicas

- [x] Direct requests to app1 and app2, and a request through nginx, return decodable PNG images containing the same public short URL. — `scripts/test-qr-replicas.ps1` (PASS, 2026-12-05).

#### Redirects and side effects

- [x] `GET /{hash}` with `Accept: image/png` continues returning **307** Temporary Redirect. The QR renderer is not invoked.
- [x] Requesting QR images does not increase the corresponding click count in PostgreSQL. — `scripts/test-qr-replicas.ps1`.
- [x] A normal redirect continues recording its click. — `QrCodeHttpTests`.

#### Status and expiration

- [x] A deactivated hash returns **410** even after the redirect cache has been populated.
- [ ] An expired hash returns **410** from the exact `expiresAt` instant onwards. The test uses a controlled clock.
- [x] Links with an expiration date are not served from an outdated redirect cache entry.

### Scale evidence

Expected architectural level: **Level 2 — asynchronous execution**.

- [x] QR generation executes outside the servlet request thread. — `QrCodeAsyncTests`.
- [x] The executor has two workers and a bounded queue of 32 jobs per replica. Excess submissions return **503** Problem Detail. — `QrCodeAsyncTests`.
- [x] Generation timeout returns **504** and encoding failures return **500** Problem Detail, without returning partial PNG data. — `QrCodeTimeoutTests`, `QrCodeEncodingFailureTests`.
- [x] The QR renderer correctly handles real encoding failures and executor rejection. — `QrCodeRendererTests`.
- [ ] Existing product k6 regression.

### Qualities

| Quality | Assessed | How to test |
| --- | --- | --- |
| **Correctness** | 5 | All acceptance criteria and Compose cross-replica checks. |
| **Scalability** | 3.5 | `scripts/test-qr-replicas.ps1` against two Compose replicas and the load balancer. |
| **Engineering** | 1.5 | AI disclosure, `./gradlew check` pass, ADR [0007](../adr/0007-qr-code.md) and `ModularityTests` pass. |

**Indicative total:** 0 / 10

### Verification commands

- `.\gradlew.bat check bootJar`: ktlint, detekt, tests, JaCoCo and modularity.
- `pwsh -File scripts/test-qr-replicas.ps1`: Compose acceptance with app1, app2, nginx, PNG decoding and public redirect.
- `docker compose --profile load run --rm k6`: existing product load test (deferred).
- QR-specific k6 command: to be added when the QR load test is implemented.

### Verification evidence — 2026-12-05

#### Compose cross-replica acceptance

**Command:**

`pwsh -File scripts/test-qr-replicas.ps1`

**Result:** PASS.

The script verified:

1. app1, app2 and nginx were ready.
2. Link creation returned the expected public URL.
3. app1 returned HTTP 200 and `image/png`.
4. app2 returned HTTP 200 and `image/png`.
5. nginx returned HTTP 200 and `image/png`.
6. The three downloaded PNG files decoded successfully using the project's ZXing verifier.
7. All three decoded values matched `http://localhost:8080/1000`.
8. QR requests did not increase the click count in PostgreSQL.
9. Resolving the public URL returned HTTP 307 with the original target in `Location`.

**PNG evidence directory:**

`build/qr-acceptance/11896bae758e4da28b216b308ab4b670/`

- `qr-11896bae758e4da28b216b308ab4b670-app1.png`
- `qr-11896bae758e4da28b216b308ab4b670-app2.png`
- `qr-11896bae758e4da28b216b308ab4b670-lb.png`

**Commit:**

### AI disclosure

- **Tools / skills:** ChatGPT;
- **Used for:** repository analysis, development guidance, code review, test design, documentation.
- **Human-reviewed:** implementation, tests, Compose verification and feature/adr documentation.
