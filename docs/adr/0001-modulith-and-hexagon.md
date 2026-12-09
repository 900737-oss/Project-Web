# ADR 0001: Modulith modules with jMolecules hexagon

- **Status:** Accepted
- **Date:** 2026-09-07
- **Deciders:** Course seed (IW 2627)

## Context

The product is a modular monolith graded as **Boot jar(s) + Compose**. We need Modulith module boundaries and an enforceable ports/adapters shape inside each module, aligned with Spring Modulith’s documented verification path.

## Decision

1. Use **Spring Modulith** application modules: `links`, `clicks` and `analytics`. [ADR 0004](0004-link-preview-broker.md) adds `preview` using the same closed boundaries and base-package event APIs.
2. Inside each module, keep **application / adapters** packages and a **domain** package where needed.
3. Mark hexagon roles with **jMolecules** stereotypes (`@Application`, `@PrimaryPort` / `@SecondaryPort`, `@PrimaryAdapter` / `@SecondaryAdapter`).
4. Enforce with `ApplicationModules.verify(defaults().withAdditionalVerifications(ensureHexagonal(SEMI_STRICT)))`.
5. Driving adapters depend on **primary ports**; driven adapters implement **secondary ports**.

## Consequences

- `SEMI_STRICT` allows secondary adapters to use application/domain types on port signatures (practical for JPA mappers). Stricter `STRICT` remains an optional grown ADR.

## Alternatives considered

| Option | Why not (for the seed) |
| --- | --- |
| ArchUnit layers only | Works, but not the Modulith-documented hexagon path |
| `ensureHexagonal(STRICT)` | Requires DTOs on every port edge; heavier for weight-0 seed |
| Global hexagon like `urlshortener-main` | Conflicts with Modulith-as-primary teaching goal |
| Flat Modulith packages | Weaker ports/adapters teaching signal |

## Evidence (defence)

- [x] [Application entry point](../../src/main/kotlin/es/unizar/urlshortener/Application.kt) and [links application ports](../../src/main/kotlin/es/unizar/urlshortener/links/application/LinkPorts.kt).
- [x] [`ModularityTests`](../../src/test/kotlin/es/unizar/urlshortener/ModularityTests.kt) exercises both boundary and hexagonal rules. Run `./gradlew test --tests '*ModularityTests'`.
- [x] [Modulith component diagram](diagrams/0004-components.puml) shows the four-module structure after ADR 0004.
