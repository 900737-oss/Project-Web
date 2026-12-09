# Feature: Create short URL

## Decision

**Owner module**: `links` | **Event-coupled**: Y (`ShortUrlCreatedEvent`)

Accept a target URL, validate it, mint a new base62 code from `short_url_seq`, persist a `ShortUrl`, and publish `ShortUrlCreatedEvent` so other modules can react.

**Traps**: invalid URLs must be rejected before minting; the same URL gets a new code on every create; the sequence must live in the database so restarts and both app replicas do not repeat codes.

**Technology hints**: `CommonsUrlValidator`; `short_url_seq` starting at `62^3` (4-character codes); `Base62`; Spring Modulith application event. See [ADR 0003](../adr/0003-sequence-short-codes.md).

---

- **Weight:** 0 (seed)
- **Event-coupled:** Y
