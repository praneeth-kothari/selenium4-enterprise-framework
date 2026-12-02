# 📚 LEARNING GUIDE — read this framework like a course

> Written for learning mode: every file in `selenium4-enterprise-framework`,
> ordered from *simplest to hardest*, with the concepts behind each line, the
> "why" behind every design decision, self-check questions, and exercises.
>
> Companion repos: `webdriverio-automation-suite` (same patterns in TypeScript),
> `llm-eval-suite` (the testing-methodology layer on top).

---

## How to use this guide

1. **Read in phase order.** Phases are ordered by dependency: config → driver
   → waits/actions → test structure → API → resilience → delivery. Later
   phases import earlier ones.
2. For every component, read in this rhythm:
   `Purpose → key code → concept → why → self-check → exercise`.
3. Keep a terminal open. Every phase ends with something you can **run**.
4. Time budget: ~4 weeks at 1 h/day (plan at the bottom).

Legend: 📄 file (line count) · 🧠 concept to learn · ❓ self-check · ✏️ exercise

---

## The big picture (how everything connects)

```
                      ┌────────────────── testng.xml suites (ui / api / parallel / breaker) ──────────────────┐
                      ▼                                                                                        │
  ┌──────────────────────── TestNG runtime ─────────────────────────┐                                           │
  │ SuiteListener ────────── banner + CircuitBreaker.reset()        │                                           │
  │ CircuitBreakerListener ── skip BEFORE invocation if open        │                                           │
  │ TestListener ─────────── per-test logging + failure screenshots │                                           │
  │ RetryAnalyzer / RetryTransformer ── one bounded retry           │                                           │
  └──────────────┬──────────────────────────────────────────────────┘                                           │
                 │ @BeforeMethod                                                                                 │
                 ▼                                                                                               │
        BaseUiTest.startDriver() ──► DriverFactory ──► DriverManager (ThreadLocal<WebDriver>)                    │
                 │                            │   local | grid | docker | k8s | browserstack | sauce | lambdatest │
                 ▼                            └── spawn retry (transient "Chrome instance exited")                │
        Page objects (LoginPage → InventoryPage → CartPage → CheckoutPage) ◄── BasePage (wait + click)       │
                 │                                                                                            │
                 └──► utils/* (WaitUtils, ElementActions, ScreenshotUtils, WindowUtils, TableUtils…)          │
                                                                                                              │
  API side:  ReqResApiTests ──► ApiClient ──► ApiFaultTolerance ──► CircuitBreaker ◄── CircuitBreakerFilter   │
                                       │              ▲   (state)              (standalone RA 7 filter)        │
                                       │              └── feeds failures with reasons                          │
                                       └──► TokenManager (single-flight OAuth) ◄── AuthRefreshFilter (401 heal)
                                                └── TokenCredentials

  Config flows everywhere through: ConfigManager (sysprop > env > env-file > properties, ${VAR} expansion)
  Reports flow to: AllureManager (+ failure screenshots / page source via TestListener)
  Stub for offline work: scripts/stub-server.py (failure injection + fake OAuth IDP)
```

---

# Phase 1 — Configuration: one class every framework needs

### 📄 `config/ConfigManager.java` (246 lines) — read FIRST

**Purpose:** a single source of truth for all settings, resolved at call-time
from four layers — strongest wins:

```
1. system property    (-Dbrowser=firefox)     ← strongest: per-run override
2. environment variable (BROWSER, API_KEY…)
3. .env file          (local developer secrets)
4. bundled properties (framework.properties → <env>.properties)  ← weakest: defaults
```

**Key code to study**
- the resolve chain — note it returns on the *first* layer that has a value
- `${VAR}` expansion — secrets never live in properties files; the file says
  `api.key=${API_KEY}` and the real value comes from the environment
- `setOverride()/clearOverride()` — runtime overrides that beat everything;
  added so tests can force config deterministically (Phase 6's clock-skew
  lab depends on this)
- per-env files: `qa/stage/prod.properties` override `framework.properties`
  (URLs differ per environment, keys don't)

🧠 Concepts: property precedence · env-var expansion · resolve-time vs
load-time lookup · 12-factor config.

❓ Self-check
1. You run `mvn test -Dbrowser=edge -Denv=stage` with `BROWSER=chrome` in the
   environment. Which browser wins — and why?
2. Why does `api.key=${API_KEY}` beat storing the key directly in the file?
3. What breaks if ConfigManager cached every value at class-load time?
   (Hint: Phase 6 changes config *during* a run.)

✏️ Exercise 1.1: add a `timeouts.viewport` property end-to-end (properties
file → resolve call → print it in SuiteListener's banner). 1.2: write a test
proving system-property beats env-var for the same key.

### 📄 `driver/Browser.java` (19) + `driver/Target.java` (~20) — tiny but load-bearing

**Purpose:** enums instead of strings — `Browser.CHROME`, `Target.GRID`.
Stringly-typed config is how typos (`firefoxx`) reach production runs.

🧠 enum parsing with a friendly error path; enums vs string constants.

### 📄 `driver/DriverManager.java` (34) — the parallelism keystone

**Purpose:** `ThreadLocal<WebDriver>` — every test thread owns its driver.

```java
private static final ThreadLocal<WebDriver> DRIVER = new ThreadLocal<>();
public static WebDriver getDriver() { return DRIVER.get(); }  // thread's own driver
public static void quit() { ...; DRIVER.remove(); }           // ALWAYS remove
```

🧠 **ThreadLocal**; why a plain static driver breaks parallel suites; why
`remove()` on quit is mandatory (TestNG *reuses* pool threads — a stale
driver would leak into the next test on that thread).

❓ 1. What does the next test on a reused thread see if `quit()` forgets
   `DRIVER.remove()`? 2. Why is DriverManager thread-safe without locks?

### 📄 `resources/config/framework.properties` (86) — the config surface

Read it as the *index of everything the framework can do*: browser/target/
grid URL/headless, retry counts, the whole `api.*` fault-tolerance block
(Phase 6), SLA budgets. Every key maps to a ConfigManager call somewhere —
find three of them.

---

# Phase 2 — The driver layer: one factory, seven targets

### 📄 `driver/DriverFactory.java` (247) — the heart of "cloud-native ready"

**Purpose:** one entry point `createDriver()` branching on `Target`:

```
LOCAL                          → Selenium Manager resolves driver + local browser
GRID / DOCKER                  → RemoteWebDriver → http://localhost:4444 (Grid 4 routes by capability)
K8S                            → same RemoteWebDriver, service DNS instead of localhost
BROWSERSTACK / SAUCE / LAMBDATEST → RemoteWebDriver + W3C vendor-prefixed options
```

**Key code to study**
- **W3C capabilities** with vendor prefixes (`bstack:options`, `sauce:options`,
  `lt:options`) — credentials flow from env vars, never from code
- **spawn retry** — driver creation retried on transient failure (added after
  a real `Chrome instance exited` error); infrastructure hiccups are noise
- the final spawn failure feeds `CircuitBreaker` — so Phase 6 already knows
  the environment is dead before a test even starts
- headless / viewport / window handling per browser

🧠 Factory pattern · capability-based routing · Selenium Manager · W3C vs
JSON-wire · transient vs permanent failures.

❓ 1. What *exactly* changes when moving from `local` to `grid`? 2. Why does
the factory notify the circuit breaker on spawn failure instead of just
throwing? 3. Where do BrowserStack credentials come from at runtime?

✏️ 2.1: add a local-Firefox profile with custom prefs. 2.2: prove ThreadLocal
isolation — run `testng-parallel.xml` printing
`Thread.currentThread().getName() + " -> " + driver.hashCode()` in two tests.

---

# Phase 3 — Waits & actions: the anti-flake toolkit

**Principle for this whole phase: no hidden sleeps, ever.** Every wait is an
explicit condition; flakiness is treated as a bug, not absorbed by `sleep()`.

### 📄 `utils/WaitUtils.java` (104)
Fluent wrappers around `WebDriverWait`/`ExpectedConditions`: visible,
clickable, invisible, text-present, frame-switch, staleness recovery. Study
*which* condition each helper picks — visibility ≠ clickability ≠ presence.

### 📄 `utils/ElementActions.java` (85)
Human-robust interactions on Selenium 4: **relative locators**
(`with(By).above/below/toLeftOf(...)` — a Selenium-4 headline feature), guarded
click (wait → scroll → click), clear-then-type.

### 📄 `utils/ScreenshotUtils.java` (76) + `WindowUtils.java` (72)
Screenshots as bytes for Allure (never file-first); window/new-window handling
(`driver.switchTo().newWindow(WindowType.TAB)` — a Selenium-4 API).

### 📄 `utils/TableUtils.java` (55)
Turns an HTML table into `List<Map<String,String>>` — the difference between
tests that break when column order changes and tests that don't.

### 📄 `utils/RandomDataUtils.java` (62) — deterministic test data
Datafaker with a **seed** (`data.seed` in config). Same seed ⇒ same "random"
data ⇒ reproducible failures. Unseeded randomness is a flake factory.

### 📄 `utils/JsonUtils.java` (66) + `utils/StorageUtils.java` (50)
Jackson helpers for API payloads; `localStorage`/`sessionStorage` via JS
execution.

❓ 1. Why is `Thread.sleep(2000)` the worst line you can write in a page
object? 2. A test fails with `StaleElementReferenceException` — which
WaitUtils pattern fixes it, and what causes staleness in the first place?
3. Why does seeded random data make failures *debuggable*?

✏️ 3.1: add `WaitUtils.forUrlContains(fragment)`. 3.2: create two users with
the same seed and assert their emails are identical.

---

# Phase 4 — Test structure: pages, listeners, parallelism

### The page-object tier
📄 `pages/BasePage.java` (32) → `Login/Inventory/Cart/CheckoutPage` (28–48 each)

**Study the dependency direction:** pages *receive* waits/actions from the
framework; they never create drivers or set timeouts. Test classes know only
page objects; page objects know only driver + utils. That one-way street is
what keeps 30-page frameworks maintainable.

### 📄 `base/BaseUiTest.java` (48)
The test parent: `@BeforeMethod startDriver()`, `@AfterMethod quit()`,
`@Listeners({SuiteListener, TestListener, RetryTransformer})`. Note why
listeners are declared **both** here and in suite XMLs (TestNG deduplicates;
IDE method-runs without a suite XML still get them — a real bug fixed
mid-project).

### 📄 `listener/TestListener.java` (54)
On start: log test name with thread. On failure: screenshot + page source as
Allure attachments *before* the retry decision. On finish: running totals.

### 📄 `listener/RetryAnalyzer.java` (36) + `listener/RetryTransformer.java` (15)
TestNG `IRetryAnalyzer` with the max count from config (`retry.max`).
Retries are **bounded and visible** — the listener logs every retry, so a
flaky test can't hide as "passing".

🧠 listener chain · retry vs re-run · the **skip-vs-fail philosophy** (a dead
environment should SKIP tests, not fail them — this thread runs through the
entire framework).

### 📄 `listener/SuiteListener.java` (29)
Suite banner (env/target/browser) + `CircuitBreaker.reset()` — fresh health
per suite; yesterday's outage must not poison today's run.

### 📄 `report/AllureManager.java` (62)
Central place for steps/attachments/labels. Allure 3 API — note what changed
vs Allure 2 (`attachment()`, `AttachmentOptions`).

### 📄 `dataprovider/DataProviderFactory.java` (84)
Data providers reading JSON/CSV from `src/test/resources/testdata/`
(`users.json` — five personas: standard, locked-out, problem, glitch,
wrong-credentials). Note **parallel=true** data providers — data rows run
concurrently, which is exactly why ThreadLocal matters (Phase 2).

### 📄 Suite XMLs: `testng.xml` (22) · `testng-parallel.xml` (22) · `testng-ui.xml` (17) · `testng-api.xml` (16) · `testng-breaker.xml` (18)
Read them as *run configurations*: thread counts, listeners, packages.
`testng-parallel.xml` runs methods in parallel across 8 threads.

❓ 1. A data provider returns 5 rows with parallel=true and 4 threads — how
many drivers exist at peak? 2. Why do listeners appear in both the suite XMLs
and `@Listeners`? 3. A test passes alone but fails in the parallel suite —
name three Phase 1–4 suspects before blaming the app.

✏️ 4.1: add a "performance-glitch user" persona to `users.json` and a test
asserting inventory still renders for it. 4.2: create a suite XML running only
`InventoryTest#sorting*` methods on 2 threads.

---

# Phase 5 — The API layer: one client, a failure taxonomy

### 📄 `api/ApiClient.java` (153) — the gateway every request flows through

**Purpose:** thin, fluent wrapper over REST Assured 7 with everything
pre-wired: base URL from config, timeouts, the `x-api-key` header, path/query
params, and Allure attachments of requests/responses.

**Key code to study**
- the single `dispatch()` path — `get/post/put/patch/delete` all funnel
  through it, so *one* place owns policy (this was a real bug fix: an early
  version let `getResponse()` bypass the 429 policy)
- the relaxed-TLS option (`api.tls.trust.all=true`) for self-signed internal
  certs in non-prod
- request/response logging to Allure — every API call is a step in the report

🧠 REST Assured spec chaining · why a single choke-point matters for policy ·
builder fluency.

❓ 1. A new `options()` verb is needed — where exactly do you add it so the
fault-tolerance policy applies automatically? 2. Why does the client attach
requests to Allure instead of `System.out`?

### 📄 `api/ApiFaultTolerance.java` (276) — the classification engine ⭐

**Purpose:** every response/exception is classified into *infrastructure
noise* (retry → skip with guidance) vs *product bugs* (fail untouched —
never masked). Read the class top-down; the Javadoc lists the taxonomy:

```
429 rate-limit      → backoff honoring Retry-After → SKIP with quota guidance
502/503/504         → idempotency-aware retry (POST/PATCH opt-in) → SKIP "upstream unavailable"
500/501             → returned untouched — a product bug must FAIL
Unresolvable host   → SKIP "check VPN/DNS or base.url.api"
Connect/timeout     → retry → SKIP "service unreachable"
TLS handshake       → SKIP + hint to enable relaxed TLS
401/403             → auth-diagnostic attachment; still FAILS naturally
HTML gateway pages  → detected and named in the skip message
SLA breach          → latency-budget warning + Allure attachment
Cascading outage    → feeds the CircuitBreaker (Phase 6)
```

🧠 **error classification** (the single most transferable idea in this
framework) · idempotency (why GET can auto-retry but POST must opt in) ·
`Retry-After` header handling · skip-vs-fail.

❓ 1. Why must a 500 never be retried by this layer? 2. A POST creates a
payment — why is automatic retry dangerous for it, and what makes it safe?
3. Why does a 429 produce a SKIP while a 401 produces a FAIL?

### 📄 `scripts/stub-server.py` (141) — the failure-injection lab

A stdlib-only Python HTTP server with env-controlled faults:
`STUB_STATUS=503` (gateway failures), `STUB_DELAY`, a **fake OAuth IDP**
(`/oauth/token`) with per-client fetch counters, `/stub/secure`,
`/stub/rotate` (server-side token eviction). This is how Phases 5–6 are
tested *offline and forever* — no internet, no real API, no quotas.

🧠 test doubles at the network boundary; deterministic failure injection.

✏️ 5.1: start `python scripts/stub-server.py` with `STUB_STATUS=503`, run
`mvn test -P api -Dbase.url.api=http://127.0.0.1:8765 -Dapi.failfast.threshold=3`
and watch the circuit open. 5.2: add a `/stub/flaky` endpoint that fails the
first 2 calls then succeeds (track count in a global) — prove the retry layer
turns it green.

### 📄 `tests/api/ReqResApiTests.java` (102) + `tests/api/StubGuard.java` (44)
The real-API suite (CRUD + JSON-schema + soft assertions) and the guard that
skips stub-backed suites gracefully when the stub is down. Study `StubGuard`'s
`catch (Exception)` — REST Assured 7 **sneaky-throws** checked exceptions
(`ConnectException` is an `IOException`!), so `catch (RuntimeException)`
misses them: a real CI bug we hit and fixed here.

---

# Phase 6 — Resilience engineering: circuit breaker + storm-proof tokens ⭐⭐

This phase is the framework's differentiator. Read in this exact order.

### 📄 `api/CircuitBreaker.java` (67) — thread-safe state, nothing more

```java
private static final AtomicInteger CONSECUTIVE_FAILURES = new AtomicInteger();
private static final AtomicBoolean CIRCUIT_OPEN = new AtomicBoolean(false);
private static volatile String tripReason = "";

recordSuccess()       → counter reset (any reachable response: 200/400/404/500)
recordInfraFailure(r) → increment; CAS the flag open at the threshold
isOpen()/getTripReason()
```

**Key idea:** a 500 proves the server is *reachable* — it resets the counter.
Only gateway/network classes count as infra failures. The CAS
(`compareAndSet(false, true)`) guarantees exactly one thread "trips" the
breaker under 15-way parallelism.

🧠 AtomicInteger/AtomicBoolean · CAS · `volatile` visibility · why the trip
reason is captured atomically with the open flip.

❓ 1. Why `compareAndSet` instead of `synchronized`? 2. Two threads fail
simultaneously at threshold-1 — how many write the tripReason? 3. Why must
`tripReason` be `volatile`?

### 📄 `api/CircuitBreakerFilter.java` (83) — the detector (REST Assured 7 API)

The standalone filter for direct-RA usage. Study the **RA 7 signature**
(`filter(FilterableRequestSpecification, FilterableResponseSpecification,
FilterContext)`), the outage classes it feeds the breaker
(502/503/504 + Connect/SocketTimeout/UnknownHost), and that it throws
**SkipException** (skip-not-fail) when already open. Note the Javadoc warning:
don't stack this *and* ApiFaultTolerance on the same request — double-counting.

### 📄 `listener/CircuitBreakerListener.java` (49) — the short-circuit

`IInvokedMethodListener.beforeInvocation` → if open, throw `SkipException`
*before the test method runs*. Critically: it also skips `@Before*` config
methods (so no browser is even spawned on a dead environment) but never
blocks `@After*` cleanup. This is the difference between "1,500 tests time
out for 15 minutes" and "3 tests fail, the rest skip in seconds".

### 📄 `api/auth/TokenCredentials.java` (38) + `api/auth/TokenManager.java` (260) ⭐

The **single-flight token cache**. Read TokenManager top-down:

1. **Striped locking** — one `ReentrantLock` per role, so role A's refresh
   never blocks role B. (Why not `computeIfAbsent`? It locks the whole map
   *bin* — unrelated roles hashing to the same bin block each other. This
   was the design's opening motivation.)
2. **Double-checked locking** — check cache → lock → check *again* → fetch.
   15 threads starting simultaneously produce exactly ONE IDP fetch.
3. **Clock-skew buffer** — "expires in 30s" is treated as expired; refresh
   happens *before* real expiry so no request ever carries a dying token.
4. **Failure cool-down** — a dead IDP isn't hammered; consecutive failures
   back off.
5. **`forceRefresh(creds, rejectedToken)` — compare-and-swap eviction**:
   `cache.remove(key, value)` removes *only if* the cached value is still the
   rejected token. In a 10-thread 401 storm: the first thread refreshes, the
   other nine find the fresh entry and proceed — ONE IDP call total.

🧠 single-flight pattern · striped locks · DCL · CAS eviction · clock skew ·
why token storms get APIs rate-limiting you.

❓ 1. Thread T1 refreshes while T2 holds the *old* token and gets a 401 —
   walk through `forceRefresh` and show why T2 does NOT refetch. 2. Why is
   the skew buffer bigger for long-lived tokens? 3. What breaks if the cache
   keyed on role name only, but two roles share one client?

### 📄 `api/auth/AuthRefreshFilter.java` (78) — the self-healing 401 filter

RA 7 filter that stamps the token, executes, and on a 401: CAS-refresh +
**exactly one** retry via `ctx.send(...)`. A 401 that survives the retry is
returned untouched — a genuine permission bug must fail, never be masked.

🧠 RA 7 `Filter` signature · `ctx.next()` returning null when the iterator is
exhausted (why the retry uses `ctx.send`) · `OrderedFilter.getOrder()` ·
sneaky-thrown checked exceptions → `catch (Exception)` with safe rethrow.

### 📄 The three proof tests (read last — they verify everything above)
- `tests/api/TokenConcurrencyTest.java` (174): **15 threads → exactly one
  fetch**; five striped roles → five fetches; skew-buffer refresh timing
- `tests/api/AuthRefreshFilterTest.java` (119): single 401 self-heals;
  **10-thread 401 storm → exactly one IDP fetch**, all requests end 200
- `tests/api/CircuitBreakerFilterTest.java` (82): trips at the *exact*
  threshold; a reachable response resets the streak; skip happens **before
  any socket opens** (asserted via the stub's counters)

✏️ 6.1: add a sixth role to the striped-lock test and predict the fetch
count before running. 6.2: change the skew buffer to 0 and prove a test
fails with an expired-token 401. 6.3: (hard) make the breaker half-open —
allow ONE probe request through after a cool-down.

---

# Phase 7 — Delivery: Maven → Docker → K8s → CI

### 📄 `pom.xml` (212)
Profiles: `-P ui`, `-P api`, `-P parallel`, `-P grid`, `-P browserstack`…;
Surefire **3.5.3 pinned** (3.6+ dropped classic TestNG suite-XML support —
a real trap documented inline); Java 21 toolchain; Allure 3 + RA 7 +
Datafaker 3 versions verified against Maven Central.

### 📄 `docker-compose.yml` (71) — the Grid 4 farm
One `selenium/hub` + `node-chrome/firefox/edge` behind **one port (4444)** —
Grid routes by capability. Study the healthchecks and why nodes register to
the hub over the shared docker network (an earlier broken version put the
hub on the default network → `UnknownHostException` → nodes self-terminated:
a real bug worth reading the fix commit for).

### 📄 `Dockerfile` (19) · `Jenkinsfile` (63) · `k8s/test-job.yaml` (45) · `.github/workflows/ci.yml`
The same test image runs everywhere: locally, in Jenkins stages, as a K8s
**Job** (batch semantics — pods that finish), and in GitHub Actions. Only the
environment variables change.

✏️ 7.1: run `docker compose up -d --wait`, then `mvn test -P grid
-Dbrowser=firefox`, and find your trace in the Grid UI at `localhost:4444/ui`.
7.2: make the K8s Job retry once on failure (`backoffLimit`) and explain when
that's wrong for tests.

---

# Glossary (the vocabulary this framework assumes)

| Term | One-line meaning | Where you met it |
|---|---|---|
| ThreadLocal | per-thread storage; the parallel-safety keystone | DriverManager |
| ContextVar (Python) | ThreadLocal's async-aware cousin | stub-server, WDIO labs |
| Double-checked locking | check → lock → re-check → build; avoids needless locks | TokenManager |
| CAS (`compareAndSet`) | atomic "flip only if still in expected state" | CircuitBreaker, forceRefresh |
| Striped locking | one lock per key/shard instead of one global lock | TokenManager |
| Single-flight | N concurrent callers share ONE expensive call | TokenManager |
| Skip-vs-fail | environment problems skip with guidance; product bugs fail | ApiFaultTolerance, listeners |
| Error classification | infra noise vs product bug — different handling per class | ApiFaultTolerance |
| Idempotency | safe-to-repeat; decides auto-retry rights | ApiFaultTolerance |
| Clock skew buffer | act before nominal expiry to survive clock drift | TokenManager |
| Sneaky-throw | library rethrows checked exceptions unchecked | RA 7 + StubGuard lesson |
| Capability routing | the grid picks a node by requested capabilities | DriverFactory, docker-compose |
| Spawn retry | transient infra noise ≠ test failure | DriverFactory |
| Golden set / judge calibration | real recorded I/O; judge quality measured vs human labels | (see `llm-eval-suite`) |

---

# The 4-week plan (1 h/day)

- **Week 1 — skeleton:** Phase 1 + 2. Run `mvn clean test -P ui` locally.
  Exercises 1.1, 1.2, 2.2.
- **Week 2 — anti-flake + structure:** Phase 3 + 4. Run the parallel suite;
  break a page object on purpose and watch the listener artifacts.
  Exercises 3.1, 4.1.
- **Week 3 — API + resilience:** Phase 5 stub labs, then Phase 6 in order
  (breaker → filter → listener → tokens). Exercises 5.1, 5.2, 6.1, 6.2.
- **Week 4 — delivery + capstone:** Phase 7 (grid via Docker; CI on your
  fork). Capstone: add a **new page + 3 tests** for a flow of your choice on
  saucedemo.com with (a) a data-provider persona, (b) one relative-locator
  assertion, (c) an API assertion via ApiClient — and get it through the CI
  gate green.

# Gotchas we hit in this project (learn from real scars)

1. **REST Assured 7 drift** — Filter signature changed; `ctx.next()` returns
   null when exhausted (use `ctx.send`); filters order by
   `OrderedFilter.getOrder()`; checked exceptions are sneaky-thrown.
2. **Surefire 3.6+ dropped TestNG suite-XMLs** — hence 3.5.3 pinned.
3. **Allure 3 API changes** — `attachment()`/`AttachmentOptions`.
4. **reqres.in 429** — shared demo key = 40 req/day/IP; the suite *skips*
   with guidance instead of failing.
5. **Encoding scars** — a CRLF compounding bug (tables rendered as raw pipes)
   and a UTF-8 BOM in a commit message; both now have regression checks in
   `llm-eval-suite`.
6. **CI emulator scars** (WDIO repo) — KVM perms, `sdkmanager` not on PATH,
   AVD-home mismatch, API 30 QEMU crash loop; the fixed lifecycle lives in
   `webdriverio-automation-suite/.github/workflows/ci.yml`.

---

*Generated from the actual build history of this framework. When in doubt,
`git log --oneline` in this repo — every design decision above has a commit
with its story.*
