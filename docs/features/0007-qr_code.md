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

- [ ] `GET /api/link/{hash}/qr` with `Accept: image/png` returns **200** and `Content-Type: image/png`
- [ ] `GET /api/link/{hash}/qr` with `Accept: image/*` returns **200** and `Content-Type: image/png`
- [ ] `GET /api/link/{hash}/qr` with `Accept: */*` returns **200** and `Content-Type: image/png`
- [ ] `GET /api/link/{hash}/qr` with no `Accept` returns **200** and `Content-Type: image/png`
- [ ] The image decodes to the absolute short URL in the `Location` header of `POST /api/link`, not the target
- [ ] That short URL resolves to **307** with `Location` = target

#### Rejection

- [ ] An unknown hash returns **404** Problem Detail and no image
- [ ] An `Accept` the endpoint cannot produce returns **406** Problem Detail
- [ ] An expired or deactivated hash returns **410** Problem Detail and no image

#### Both replicas

- [ ] A QR request that the load balancer sends to either replica returns a PNG of the same short URL

#### Redirects and side effects

- [ ] `GET /{hash}` with `Accept: image/png` continues returning **307** Temporary Redirect. The QR renderer is not invoked.
- [ ] Requesting a QR does not publish `ClickLoggedEvent` or increase click statistics. A normal redirect continues recording its click.

#### Status and expiration

- [ ] A deactivated hash returns **410** even after the redirect cache has been populated.
- [ ] An expired hash returns **410** from the exact expiresAt instant onwards. The test uses a controlled clock.

### Scale evidence

- [ ] Level 2 — asynchronous execution of QR generation with bounded queue and rejection of excess work.
- [ ] Bounded Execution - Saturation returns **503** Problem Detail. timeout and encoding failures return documented errors. No partial PNG is returned.
- [ ] Product regresion - QR requests run alongside creation, redirects, SSE and WebSocket without unexpected failures. The existing product `k6` test also passes.

### Qualities

| Quality | Assessed | How to test |
| --- | --- | --- |
| **Correctness** | 0 | Acceptance tests for this feature |
| **Scalability** | 0 | Scale evidence above. Not `ModularityTests`. |
| **Engineering** | 0 | Hard gates: AI disclosure + `./gradlew check`. Then ADR + `ModularityTests`: both → **1.5**, one → **0.75**. |

**Indicative total:** 0 / 10

### AI disclosure

- **Tools / skills:** Codex agent; ChatGPT.
- **Used for:** project analysis, feature planning and documentation drafting.
- **Human-reviewed:** Project structure, instructor requirements and documentation have been reviewed.