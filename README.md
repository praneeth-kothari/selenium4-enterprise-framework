# Selenium 4 Enterprise Framework

Enterprise-grade test automation platform: **Selenium 4 + TestNG** with method-level
parallel execution, cloud-native deployment (Grid 4 / Docker / Kubernetes / BrowserStack /
Sauce Labs / LambdaTest), built-in **REST Assured API testing** with an enterprise
fault-tolerance layer, single-flight OAuth2 token management and **Allure 3** reporting.

Every dependency is the latest stable release, verified against Maven Central.

| Component | Version | Purpose |
|---|---|---|
| Selenium Java | 4.54.0 | Web UI automation (drivers auto-resolved by Selenium Manager) |
| TestNG | 7.12.0 | Parallel engine, data providers, retry |
| REST Assured | 7.0.0 | API testing + JSON Schema validation |
| Allure TestNG | 3.1.1 | Reporting |
| Jackson | 2.23.0 | JSON test data / payload mapping |
| AssertJ | 3.27.7 | Fluent + soft assertions |
| Datafaker | 3.0.0 | Synthetic test data (seedable) |
| Surefire | 3.5.3 | Test execution (3.5.x = classic TestNG suite XML support) |

## Feature matrix

| Capability | Where | Status |
|---|---|---|
| Method-level parallel UI tests (4-8 threads) | `testng.xml`, `testng-parallel.xml` | verified |
| Parallel data-provider matrix (JSON driven) | `DataProviderFactory` | verified |
| One isolated browser per test (ThreadLocal) | `DriverManager` | verified |
| Local / Grid / Docker / K8s targets | `DriverFactory` | verified (local + grid) |
| BrowserStack / Sauce Labs / LambdaTest | `DriverFactory` vendor caps | ready (env-var creds) |
| Chrome / Firefox / Edge (+ Safari on cloud) | `Browser` enum | verified |
| Automatic retry of failed tests | `RetryAnalyzer` + `RetryTransformer` | verified |
| Automatic retry of browser-spawn failures | `DriverFactory` (3 attempts, backoff) | verified |
| Failure screenshots + page source -> Allure | `TestListener` | verified |
| REST API CRUD + JSON Schema + soft asserts | `ApiClient`, `ReqResApiTests` | verified |
| Externalized JSON/CSV test data | `src/test/resources/testdata` | verified |
| Synthetic data (unique emails, names, ...) | `RandomDataUtils` (Datafaker) | verified |
| Allure report with environment panel | `AllureManager` | verified |
| Layered config (sysprop > env > file) + runtime overrides | `ConfigManager` | verified |
| npm task runner (Playwright-style commands) | `package.json` | verified |
| API fault tolerance (429/5xx/DNS/TLS/SLA taxonomy) | `ApiFaultTolerance` | verified |
| Circuit breaker + skip-before-invocation listener | CircuitBreaker, CircuitBreakerListener | verified |
| Standalone outage-detection filter (direct RA usage) | CircuitBreakerFilter | verified |
| Single-flight OAuth2 tokens (striped locks + DCL + skew buffer) | `TokenManager` | verified |
| Self-healing 401 retry (CAS refresh, single IDP call per storm) | `AuthRefreshFilter` | verified |
| Failure-injection + OAuth stub for offline testing | `scripts/stub-server.py` | verified |
| CI: GitHub Actions + Jenkins | `.github/workflows/ci.yml`, `Jenkinsfile` | ready |
| Docker runner image + K8s Job | `Dockerfile`, `k8s/test-job.yaml` | ready |

## Quick start

Prerequisites: JDK 21+ and Maven. The npm task runner (below) additionally needs Node 18+.

```bash
# Plain Maven
mvn test                        # default: UI + API, 4 parallel threads, headless Chrome
mvn test -P parallel            # 8 threads
mvn test -P api                 # API only (no browser)
mvn test -P ui                  # UI only
mvn test -Dbrowser=firefox      # switch browser
mvn test -Dheadless=false       # see the browser
mvn allure:serve                # open the Allure report
```

No WebDriver binaries to install - **Selenium Manager** (built into Selenium 4)
resolves the correct driver automatically.

## Task runner: npm scripts (Playwright-style DX)

Java projects don't need `package.json` - Maven is the build tool and its profiles
(`-P ui`, `-P grid`, ...) are the native equivalent. This repository *additionally*
ships a dependency-free `package.json` that wraps Maven, so the team (and CI) can
drive the suite exactly like a Playwright project. npm never touches Java code -
it just shells out to Maven.

```bash
npm test                  # full default suite (UI + API, 4 parallel threads)
npm run test:ui           # UI suite only, 4 parallel headless Chrome threads
npm run test:api          # API suite only (no browser, runs anywhere)
npm run test:parallel     # 8 parallel threads
npm run test:headed       # watch the browsers
npm run test:firefox      # / test:edge - switch local browser
npm run grid:up           # start the Docker browser farm
npm run test:grid         # farm up + suite against the farm
npm run test:browserstack # / test:saucelabs / test:lambdatest
npm run report            # generate + serve the live Allure report
```

Full script inventory (see `package.json`): `test`, `test:ui`, `test:api`,
`test:parallel`, `test:headed`, `test:firefox`, `test:edge`, `grid:up`,
`grid:down`, `test:grid`, `test:grid:firefox`, `test:grid:chrome`,
`test:browserstack`, `test:saucelabs`, `test:lambdatest`, `report`,
`report:generate`, `docker:build`, `clean`. Extra Maven flags pass straight
through: `npm run test:ui -- -Denv=stage -Dbrowser=edge`.

## Architecture

```
src/main/java/com/enterprise/framework        <- reusable framework core
  config/    ConfigManager          layered config: sysprop > env var > {env}.properties > defaults,
                                     ${ENV_VAR} placeholder expansion, runtime overrides (12-factor)
  driver/    Target, Browser        execution target + browser enums
             DriverManager          ThreadLocal container - parallel-safe by design
             DriverFactory          local / Grid 4 / Docker / K8s / BrowserStack / Sauce / LambdaTest
  listener/  RetryAnalyzer          automatic rerun of failed tests (retry.max)
             RetryTransformer       wires retry into every @Test
             TestListener           failure screenshots + page source -> Allure, thread-aware logs
             CircuitBreakerListener skips tests BEFORE invocation when the breaker is open
                                    (also skips @Before* config - no browser spawn on a dead env)
             SuiteListener          environment banner + Allure metadata + breaker reset
  report/    AllureManager          environment info, screenshot/text/JSON attachments
  api/       ApiClient              REST Assured wrapper: base spec, timeouts, API-key header,
                                     managed-OAuth injection, relaxed-TLS option, Allure attachments
             ApiFaultTolerance      enterprise failure taxonomy: 429/5xx/DNS/TLS/401 handling,
                                     SLA budgets; delegates health state to CircuitBreaker
             CircuitBreaker         thread-safe breaker state (AtomicInteger/AtomicBoolean) with trip
                                     reason; any of 15+ parallel threads can trip it
  auth/      TokenManager           single-flight OAuth2 cache: striped per-role ReentrantLocks,
                                     double-checked locking, clock-skew buffer, CAS forceRefresh
             TokenCredentials       immutable per-role client-credentials (env-var sourced)
             AuthRefreshFilter      self-healing 401 retry - compare-and-swap refresh means a
                                     10-thread 401 storm triggers exactly ONE IDP call
  dataprovider/ DataProviderFactory JSON + CSV externalized data providers (parallel)
  utils/     WaitUtils, ElementActions, ScreenshotUtils, WindowUtils,
             StorageUtils, TableUtils, RandomDataUtils, JsonUtils

src/test/java                                 <- demo suite
  base/BaseUiTest                  fresh driver per test method (parallel-safe)
  tests/ui/  LoginTest             data-driven login matrix (users.json)
             InventoryTest          catalog, sorting, cart state
             E2EShoppingTest        full purchase journey with synthetic customer data
  tests/api/ ReqResApiTests         CRUD + JSON schema + soft assertions
             TokenConcurrencyTest   15-thread single-flight + striped + skew proofs
             AuthRefreshFilterTest  401-storm proof: 10 threads -> ONE IDP fetch
  pages/     LoginPage, InventoryPage, CartPage, CheckoutPage
```

## Parallel execution

- `testng.xml`: `parallel="methods"`, 4 threads, `data-provider-thread-count="4"`
- `testng-parallel.xml`: 8 threads for grid/cloud farms (`npm run test:parallel`)
- Every test gets its own isolated browser via `DriverManager` (ThreadLocal)
- Data providers are marked `parallel = true`, so each data row is a candidate
  for its own thread (the login matrix runs 5 browsers concurrently)

## Cloud native

| Target | Maven | npm | Notes |
|---|---|---|---|
| Local | `mvn test` | `npm test` | Any machine, Selenium Manager handles drivers |
| Docker/Grid | `docker compose up -d && mvn test -P grid` | `npm run test:grid` | Real Grid 4 (hub + chrome/firefox/edge nodes) behind a single port 4444; 4 sessions per node, 12 total |
| Kubernetes | `kubectl apply -f k8s/test-job.yaml` | - | Runner Job against the grid Helm chart service |
| BrowserStack | `mvn test -P browserstack` | `npm run test:browserstack` | `BROWSERSTACK_USERNAME` / `BROWSERSTACK_ACCESS_KEY` |
| Sauce Labs | `mvn test -P saucelabs` | `npm run test:saucelabs` | `SAUCE_USERNAME` / `SAUCE_ACCESS_KEY` |
| LambdaTest | `mvn test -P lambdatest` | `npm run test:lambdatest` | `LT_USERNAME` / `LT_ACCESS_KEY` |

Cloud capabilities use the W3C vendor-prefixed maps (`bstack:options`,
`sauce:options`, `LT:Options`) with build names auto-derived from CI variables.
Credentials are **only** read from environment variables (12-factor).
Transient browser/hub spawn failures are retried automatically (3 attempts).

## Configuration

Layered resolution (highest wins):

1. Runtime override: `ConfigManager.setOverride(key, value)` (tests/dynamic config)
2. System property: `-Dbrowser=firefox -Dtarget=grid -Denv=stage`
3. OS environment variable: `BROWSER`, `TARGET`, `ENV`, `API_KEY`...
4. Environment file: `src/main/resources/config/{env}.properties` (qa / stage / prod)
5. Default file: `src/main/resources/config/framework.properties`
6. A local, never-committed `config/framework.properties` in the project root

| Key | Default | Meaning |
|---|---|---|
| `env` | `qa` | Selects `config/{env}.properties` |
| `browser` / `headless` | `chrome` / `true` | Browser and headless mode |
| `target` | `local` | local / grid / docker / kubernetes / browserstack / saucelabs / lambdatest |
| `grid.url` | `http://localhost:4444` | Selenium Grid endpoint |
| `base.url.ui` / `base.url.api` | saucedemo / reqres | Applications under test |
| `api.key` | `reqres-free-v1` | Sent as `x-api-key` (env override: `API_KEY`) |
| `page.load.timeout` / `default.timeout` | `30` / `10` | Timeouts (seconds) |
| `retry.max` | `1` | Automatic reruns per failed test |
| `api.resilience.enabled` | `true` | Master switch for all API fault-tolerance policies |
| `api.rate.limit.retries` / `backoff.millis` | `1` / `2000` | HTTP 429 retry policy |
| `api.skip.on.rate.limit` | `true` | Skip (not fail) when an external quota is exhausted |
| `api.retry.5xx.max` / `backoff.millis` | `2` / `1500` | Gateway 502/503/504 retry policy (idempotent verbs) |
| `api.retry.connect.max` / `backoff.millis` | `1` / `1000` | Connection-failure retry policy |
| `api.tls.trust.all` | `false` | Relaxed TLS for non-prod self-signed certs |
| `api.sla.warn.millis` | `5000` | Latency budget; SLA warnings beyond it (0 = off) |
| `api.failfast.enabled` / `threshold` | `true` / `5` | Circuit breaker for cascading outages |
| `oauth.token.url` / `oauth.client.id` / `oauth.client.secret` | empty | Managed OAuth2 (client credentials); secrets via env vars |
| `auth.clock.skew.seconds` | `30` | Token refresh happens this long BEFORE real expiry |
| `auth.fetch.attempts` / `backoff` / `cooldown.seconds` | `2` / `1000` / `10` | Token-fetch resilience for a dead IDP |

## API testing

`ApiClient` wraps REST Assured with the framework conventions - base URI/paths,
JSON content type, timeouts, the `x-api-key` header, managed-OAuth injection,
request/response logging and automatic Allure attachments:

```java
ApiClient.post("/users", Map.of("name", "morpheus", "job", "leader"))
        .body("id", notNullValue())
        .body("createdAt", notNullValue());

ApiClient.get("/users/{id}", null, Map.of("id", "2"))
        .body(JsonSchemaValidator.matchesJsonSchemaInClasspath("schemas/user-schema.json"));
```

JSON Schema files live in `src/test/resources/schemas/`.

### Rate limits (HTTP 429)

Public demo APIs throttle heavy use - ReqRes's anonymous key allows only
**40 requests/day per IP**. The framework handles this at the API layer:
brief retry with backoff (capped by `Retry-After`), then tests are marked
**SKIPPED with an actionable message** instead of failing the build - real
API failures are never masked. Configure via `api.rate.limit.*` and
`api.skip.on.rate.limit`. For a higher limit, create a free key at
app.reqres.in and export it as `API_KEY`.

## Concurrent token management (OAuth2, storm-proof)

In a 15+ thread parallel suite, a naive `computeIfAbsent(key, k -> httpFetch())`
holds the map bin lock during the network call (blocking unrelated roles that
share the bin), and an unsynchronized check makes all 15 threads hit the OAuth
server in the same millisecond - 429s, or servers that rotate tokens on
concurrent issuance invalidate each other''s tokens.

`TokenManager` implements the production-grade solution:

1. **Striped locking** - one fair `ReentrantLock` per role; unrelated roles
   never block each other, and exactly one thread per role per validity window
   performs the fetch (double-checked locking)
2. **Clock skew buffer** - cached validity is `now + expires_in - skew`
   (default 30s), so refresh happens BEFORE the real expiry; threads never
   consume a borderline-expired token
3. **Compare-and-swap refresh** - `forceRefresh(creds, rejectedToken)` only
   evicts the cache if it still holds the REJECTED token. When 10 threads
   simultaneously receive a 401 after a server-side revocation, the first
   thread refreshes from the IDP and the other nine pick up the fresh token
   immediately - **exactly one IDP call per 401 storm**
4. **Failure cool-down** - a dead auth server is not hammered by queued
   threads; they skip for a cool-down window and feed the circuit breaker

Usage - automatic via configuration (every ApiClient request gets a fresh
`Authorization: Bearer` header, refreshed only when needed):

```properties
oauth.token.url=https://idp.mycompany.com/oauth2/token
oauth.client.id=...        # set via OAUTH_CLIENT_ID env var
oauth.client.secret=...    # set via OAUTH_CLIENT_SECRET env var
```

Or explicit multi-role usage in tests:

```java
String adminToken = TokenManager.getToken(adminCreds);
String userToken  = TokenManager.getToken(userCreds);
TokenManager.forceRefresh(creds, rejectedToken); // after a 401
```

All of this is verified live by `TokenConcurrencyTest` (15 threads -> 1 fetch;
5 roles -> 5 parallel fetches; skew-buffered refresh before expiry) and
`AuthRefreshFilterTest` (10-thread 401 storm -> 1 IDP fetch, all requests
ultimately 200) against the instrumented stub.

## Enterprise API fault tolerance

Real-world enterprise API suites spend more time on infrastructure noise than
on product bugs - the framework classifies every failure automatically:

| API failure class | Framework behavior |
|---|---|
| HTTP 429 (rate limit) | backoff retry honoring `Retry-After` -> skip with quota guidance |
| HTTP 502/503/504 (gateway/maintenance) | idempotency-aware retries -> skip "upstream unavailable" |
| HTTP 500/501 | **fails as-is** - product bugs are never masked |
| Unresolvable host (VPN/DNS) | skip with "check VPN/DNS / base.url.api" guidance |
| Connection refused / timeouts | retry -> skip "service unreachable" |
| TLS handshake failures (self-signed) | skip + hint: enable `api.tls.trust.all` for non-prod |
| HTTP 401/403 (expired token) | auth-diagnostic Allure attachment + self-healing retry filter |
| HTML gateway error pages | detected and explained in the skip message |
| SLA breaches | latency-budget warning + Allure attachment |
| Cascading environment outage | **circuit breaker** - see below |

### Circuit breaker for crashed environments

In a CI/CD pipeline running 1,500 API tests, a downstream crash (Kubernetes
pod crash loop, 502/503, ConnectException) must not burn 15 minutes of compute.
`CircuitBreaker` counts consecutive infrastructure failures - business
assertion failures never count - and once the threshold is crossed
(`api.failfast.threshold`, default 5):

1. `CircuitBreakerListener.beforeInvocation` skips remaining tests (and their
   @Before* setup methods) with the trip reason - not even a browser is spawned
2. `ApiFaultTolerance` skips new API calls instantly
3. Any response that proves the server is reachable (200, 400, 404 - even 500,
   a product bug) resets the counter; the trip reason names the last error

**Standalone outage filter** for custom/direct REST Assured calls (outside `ApiClient`): add `new CircuitBreakerFilter()` to the spec - it skips before the socket when open, records 502/503/504 + network outages, and resets on reachable responses. A dedicated suite covers it: `mvn test -DsuiteXml=testng-breaker.xml -Dapi.failfast.threshold=3` (stub running).`n`n**Test the policies offline** with the bundled failure-injection + OAuth stub:

```bash
$env:STUB_STATUS = "503"; python scripts/stub-server.py    # serve HTTP 503 everywhere
mvn test -P api -Dbase.url.api=http://127.0.0.1:8765 -Dapi.failfast.threshold=3
$env:STUB_TOKEN_TTL = "2"; python scripts/stub-server.py   # short-lived tokens for skew tests
```

## Reporting

- Allure results are written to `target/allure-results` for every run
- `mvn allure:serve` (or `npm run report`) opens a live report with environment
  info, steps, screenshots and page-source attachments for every failure
- Failure artifacts (screenshot + DOM dump) attach automatically; retry
  outcomes are visible per attempt

## Resilience

- **Test-level retry**: every `@Test` gets `RetryAnalyzer` (`retry.max`)
- **Driver-spawn retry**: `DriverFactory` retries session creation 3 times
- **No hidden waits**: implicit waits stay disabled; explicit/fluent waits only
- **Circuit breaker**: see Enterprise API fault tolerance above

## Test data

- `testdata/users.json` - profiles consumed row by row by the data provider
- CSV via `DataProviderFactory.fromCsv(...)`
- Synthetic values via `RandomDataUtils`; `-Ddata.seed=42` for reproducibility

## Extending the framework

1. **New page** - extend `BasePage`, keep locators as private `By` constants
2. **New test** - extend `BaseUiTest`, add Allure `@Epic/@Feature/@Story`
3. **New API** - call `ApiClient` directly; add schemas under `schemas/`
4. **New environment** - add `config/{env}.properties`, run with `-Denv=...`

## Running in Eclipse

1. `File > Import... > Maven > Existing Maven Projects` -> select this folder
2. Install **TestNG for Eclipse** from the Marketplace (adds Run As > TestNG Test)
3. Right-click a method/class -> `Run As > TestNG Test`; right-click
   `testng.xml` -> `Run As > TestNG Suite` (full parallel run)
4. Maven: `Run As > Maven build...` with goals like `test -P grid`; pass
   parameters (browser, headless) and environment variables (cloud creds)
5. npm/docker: External Tools (npm.cmd + `run test:ui`) or the built-in Terminal
6. Allure: Maven goal `allure:serve`

The `@Listeners` annotation on the base/test classes gives IDE runs the same
retry, screenshots, circuit breaker and Allure behavior as Maven runs.

## CI/CD

- .github/workflows/ci.yml - API suite (the workflow starts the failure-injection + OAuth
  stub, so the token-concurrency and 401-storm proofs run in CI too), UI matrix
  (chrome/firefox), a
  self-hosted Grid 4 job via docker compose, opt-in cloud jobs
- `Jenkinsfile` - declarative pipeline with a browser matrix and Allure

## Utilities showcase

```java
WaitUtils.waitForVisible(locator);              // explicit waits everywhere
WaitUtils.clickWithFallback(locator);           // click + JS fallback for overlays
ElementActions.below(anchor, targetLocator);    // Selenium 4 relative locators
WindowUtils.openInNewTab(url);                  // Selenium 4 newWindow API
StorageUtils.localStorageItem("session");       // cookies/localStorage/sessionStorage
TableUtils.readTable(tableLocator);             // HTML tables -> structured rows
RandomDataUtils.email();                        // unique synthetic data
DataProviderFactory.fromJsonMap("testdata/users.json");
```

## Demo application

The UI suite targets [Swag Labs](https://www.saucedemo.com) and the API suite
targets [ReqRes](https://reqres.in) - both public, free practice targets.
ReqRes's shared demo key is rate-limited (40 req/day per IP); set your own
key with the `API_KEY` environment variable for heavier use. Swap
`base.url.ui` / `base.url.api` in the config files for your own stack.

## FAQ

**Does this support `package.json` / `npm run` like Playwright?**
Yes - a dependency-free `package.json` acts as a task-runner facade over
Maven; `npm test`, `npm run test:grid`, `npm run report`, ... all work like a
Playwright project. No npm dependencies to install.

**Why TestNG instead of JUnit 5?** Method/suite parallelism, parallel data
providers, per-test retry and suite XML - the mature enterprise model.

**Where do drivers come from?** Selenium Manager, embedded in Selenium 4.

**How do I add a cloud provider?** Extend `Target` + `DriverFactory` with the
vendor W3C options map and hub URL; credentials come from env vars.
