Conventions for the test toolchain and the checks every change must pass.

# Test Infrastructure Standards

### Testcontainers with Real PostgreSQL
Backend integration tests use JUnit with Testcontainers running a real PostgreSQL instance (`postgres:18`): no H2 or in-memory substitutes. `TestcontainersConfiguration` declares the container as a `@Bean` annotated `@ServiceConnection`, so Spring Boot wires `spring.datasource.*` from it with no `@DynamicPropertySource`. Liquibase runs the real changelog against it under the `test` profile (contexts `schema` only), so tests see the production schema and never the dev seed. Two suites need the demo data and add the `dev` context, which gives each an application context and therefore a container of its own, never the shared database: `ResetDemoDataScriptTests`, which tests `scripts/reset-demo-data` and adds the context through `@TestPropertySource`, and the chat's eval classes on `ChatEvalSupport` (`ChatEval`, `ChatWriteEval`), which share that context between them and run the script before every case through the same `ResetDemoDataScript`, so a case that writes leaves nothing to the next. Server suites that need a real port extend `RandomPortContext` (`RANDOM_PORT`, the shared container, `@ActiveProfiles("test")`), which also holds the shared HTTP helpers (a non-throwing `RestClient`, cookie handling, CSRF priming, `login`).

### A Test Isolates the Values Its Outcome Depends On
The suites on `RandomPortContext` share one database for the whole run, and the rows a test creates stay for the tests after it. The check for every test: would its assertions hold if an earlier test had already created a row with the same value? When they would not, the test makes the value unique (`ChatServerContext.unique` for a display name); when they would, a fixed value stays, because it reads better. The failure is silent: the chat reads a full display name as a person only while one account has it, three tests each created a "Ben Barker", and a test of that name passed for a reason it did not state.

### Every SPA API Path Is Checked Against the Contract by the Type Checker
Every `/api/...` path the SPA calls must exist in the exported OpenAPI contract. A hook calling an endpoint the backend never mapped leaves a dead screen that nothing else catches: backend tests never call it, frontend unit tests mock `fetch`, and the drift check stays green because `docs/api/openapi.json` is accurate but incomplete.

The guard is the type checker. Each path is a named constant in its feature hook (`frontend/src/features/auth/use-auth.ts`, `frontend/src/features/meta/use-meta.ts`) declared `satisfies keyof paths`, with `paths` from the generated `frontend/src/api/types.gen.ts`, so `pnpm typecheck` fails on a path the contract lacks; `api()` takes the constant, never an inline `/api/...` string. A path with parameters is declared in its templated contract form (`'/api/tickets/{id}' satisfies keyof paths`) and filled in at the call site.

### Spy Sets and Imported Configurations Are Part of the Context Key
Spring's test context cache keys a context on every `@MockitoSpyBean`/`@MockitoBean` set, `@Import`-ed or nested `@TestConfiguration` class, `@ActiveProfiles`, property source and `@DynamicPropertySource` method, so a suite with its own copy of any starts its own application context (past 32 contexts the cache evicts and restarts them). Share instead:
- `RANDOM_PORT` suites extend `RandomPortContext`;
- spy suites share one base class holding the union of the spies, reset before each test;
- a `@TestConfiguration` goes top-level once a second suite imports it (a nested one matches only its own suite).

Separate contexts stay only where the difference is the point (another profile, a startup refusal).

### A Resource-Removal Red Gate Needs `target/classes` Cleared Too
To prove a red gate by **removing** a resource (a Liquibase changeset, a fixture file), also delete it from `target/classes` (or `target/test-classes`), or run `./mvnw clean` first: `maven-resources-plugin` never deletes a resource that left `src/`, so the stale copy stays on the classpath and the gate passes **vacuously**. A gate that will not go red is the signal to check the classpath before concluding the guard works.

### Contract Export and the Drift Check
`OpenApiExportTests` **is** the contract generator: it rewrites `docs/api/openapi.json` during `verify`, so a scoped `-Dtest=` run rewrites it too; commit only an export from a full `./mvnw verify`.

A change adding to the contract something the SPA already uses (a new response field, a new path constant) cannot get there in one full build: the SPA builds first and its `tsc -b` checks against the old `types.gen.ts`, failing on the very field the tests would export. Export with the SPA build skipped, regenerate the types, then run the full build:

```
./mvnw -Dskip.frontend verify
pnpm -C frontend generate:api
./mvnw verify
```

CI (`.github/workflows/ci.yml`) runs the drift check after `./mvnw verify` on every pull request and only reports drift, so run it locally before each commit that touches the API:

```
pnpm -C frontend generate:api
git diff --exit-code docs/api/openapi.json frontend/src/api/types.gen.ts
```

A non-empty diff means the contract or generated types are stale: commit the regenerated files with the change that caused them.

### Frontend Tooling Runs on Node 24
`frontend/package.json` requires `node >=24` and `.nvmrc` says so; on an older Node, Vitest aborts before loading any test (`webidl.util.markAsUncloneable is not a function` from undici/jsdom), which reads like a broken suite. Every frontend command (`pnpm test`, `pnpm typecheck`, `pnpm lint`, `pnpm format`, `pnpm format:check`, `pnpm dev`) needs Node 24 on PATH, from a version manager that reads `.nvmrc` (`nvm use`, `fnm use`) or a system package; check the Node version first when Vitest fails on import. The Maven build downloads its own Node for the packaged frontend build.
