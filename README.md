# URL Shortener

Group H's URL shortener includes the three seed features and five [grown features](docs/features/README.md). The graded product runs one Spring Boot application image on two replicas behind nginx, with shared PostgreSQL, Redis and RabbitMQ.

## Start the product

With Docker running, start the stack from the repository root. Stop any local `bootRun` process first because both use port 8080.

```sh
docker compose up --build -d --wait
docker compose ps
```

The load balancer is at `http://localhost:8080`. Both application replicas use the Spring profiles `docker,broker`. Set `URLSHORTENER_PUBLIC_BASE_URL` before starting Compose if you use a different public origin. To run locally with in-memory HSQLDB and in-process click handling, use `./gradlew bootRun`.

## Run tests and build the jar

The Gradle wrapper requires JDK 25. On Windows PowerShell, use `.\gradlew.bat` in place of `./gradlew`. Leave Docker running for the PostgreSQL, RabbitMQ and Redis integration tests.

```sh
./gradlew test
./gradlew check bootJar
```

`check` runs ktlint, detekt, the test suite, and the 60% JaCoCo line coverage gate. `ModularityTests` verifies closed module boundaries and the jMolecules `SEMI_STRICT` hexagon. The jar is `build/libs/urlshortener.jar`. Find the aggregate report at `build/reports/jacoco/test/html/index.html` and the per-module reports under `build/reports/jacoco/`.

The 2026-12-08 delivery check passed all 185 tests with Docker, including both modularity checks. JaCoCo recorded 1,104 of 1,130 lines covered (97.70%).

With the Compose stack running, these PowerShell scripts exercise the grown features:

```powershell
pwsh -File scripts/test-preview-replicas.ps1
pwsh -File scripts/test-csv-replicas.ps1
pwsh -File scripts/test-redirect-cache.ps1
pwsh -File scripts/test-qr-replicas.ps1
pwsh -File scripts/test-async-click-ingestion.ps1
```

The redirect-cache script temporarily stops RabbitMQ and restores it afterwards. Run it separately from the other Compose checks and the load test.

## Run the load test

With the Compose stack running:

```sh
docker compose --profile load run --rm k6
```

The default run uses 5 virtual users for 30 seconds. It checks creation (201, with a hash) and redirection (307) through nginx. k6 reports throughput, latency and failed checks, and exits nonzero if any check fails. For host k6, run `k6 run scripts/load.k6.js` against the default URL or set `BASE_URL` for another origin.

On 2026-12-08, the default run against both Compose replicas completed 1,911 checks with zero failures and 1,274 requests with zero HTTP errors. Throughput was 42.19 requests per second and p95 request latency was 32.14 ms.

## Demo and defence

Using HTTPie, create a short link, request the redirect, and query statistics. Copy the hash returned by the first request. Repeat the stats request until `totalClicks` is `1`. The click is processed asynchronously.

```text
http --form POST http://localhost:8080/api/link url=https://example.com
http GET http://localhost:8080/<hash>
http GET http://localhost:8080/api/stats/<hash>
```

- [Feature cards and evidence](docs/features/README.md)
- [Architecture decisions and evidence](docs/adr/README.md)
- [Presentation and demo notes](docs/PRESENTATION.md)

Include the completed, git-ignored `TEAM.md` in the Moodle ZIP. It contains team ownership and the integration owner.
