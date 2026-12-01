Structural conventions for the Spring Boot backend: package layout, auth, the API contract and migrations.

# Backend Architecture Standards

### One Module, Packages by Feature
The backend is one Maven module (`app.retrofit:retrofit`) and one jar that also serves the built SPA, in plain feature packages under `app.retrofit`: no Spring Modulith (no module `package-info`), no multitenancy.

- `app.retrofit.platform`: cross-cutting infrastructure (problem+json errors, validation helpers, SPA serving, `GET /api/meta`).
- `app.retrofit.auth`: session login, CSRF, the `app_user` table and the session endpoints.
- Features (organizations, tickets, ...) are sibling packages `app.retrofit.<feature>`, never sub-packages of `platform` or `auth`.

A feature package holds its controller, services, repositories and DTOs side by side, with no layer packages.

### Package-Private by Default
Classes, records and their members are package-private unless another package needs them. A type is public only when it has a caller outside its package; today those are `ProblemException`, `FieldError`, `Validations` and `RefusalLog` in `platform`, which `auth` uses (`RefusalLog` from `SecurityConfig`), `Role` in `auth`, which `organization.CallerLookup` reads and the server test helpers (`TestUsers`) use to create users, `AuthProblems` in `auth`, whose `unauthenticated` refusal `organization.CallerLookup` throws for a caller who is disabled or gone, `Caller` and `CallerLookup` in `organization`, through which `ticket` resolves the signed-in user, `OrganizationAccess` in `organization` with `Organization`, `Team` and `TeamMember` (the type of `Team.members`), through which the chat resolves organization and team names, and `TicketQueries` in `ticket` with the types its `list` and `find` take and return (`TicketFilter`, `TicketPageRequest`, `TicketSort`, `TicketPage`, `TicketSummary`, `TicketDetails`, `TicketComment`, `TicketAuditEntry`, `AuditedField`, `TicketLink`, `LinkRelation`, `TicketAction`, `NamedRef`, `ResponseSla`, `TicketStatus`, `TicketCategory` and `TicketPriority`), which the chat's tools call as the signed-in user, and `TicketCommands` in `ticket` with `TicketChanges.Field`, which `assign` takes for the assignee, and `EntityTags.format`, which spells the `If-Match` of the version the chat's write tools read (lesson 2, chat ADR 0011). A caller in `src/test` counts: a type the tests need from another package is public for them, and its Javadoc says so. Making a type public is a deliberate API decision for the package, not an IDE default.

### Session-Cookie Authentication
Spring Security with session cookies (same-origin SPA), not JWT or token auth. `POST /api/auth/login` takes JSON credentials, invalidates any existing session and creates a new one (session fixation protection), and stores the `SecurityContext` there. Sessions are stored by Spring Session JDBC in PostgreSQL with an 8h inactivity timeout; the cookie is HttpOnly, Secure and SameSite=Lax. Every login failure (wrong password, unknown or disabled account, blank fields) answers the same 401 `auth/invalid-credentials`. CSRF uses Spring Security's `csrf.spa()` with a `CookieCsrfTokenRepository.withHttpOnlyFalse()` bean (SameSite=Lax); the `XSRF-TOKEN` cookie is rendered on every response, so the SPA's first session query primes it. Login rotates the token and logout clears it, because with formLogin and logout disabled Spring Security does neither. Roles are `USER` and `SUPPORT`, held on the `app_user` row; `EnabledUserFilter` reloads that row on every signed-in `/api` request (login, logout and the public `GET /api/meta` excepted), so a disabled or deleted account loses its live sessions at once with a 401 `auth/unauthenticated`. Every refusal is logged once with its slug, path and principal, never a credential: by `ProblemDetailAdvice`, or by `SecurityConfig` for the filter chain's own 401 and 403, both through the shared format in `platform.RefusalLog`.

### OpenAPI as Single Contract Source of Truth
springdoc-openapi defines the contract: `OpenApiExportTests` writes it to the committed `docs/api/openapi.json` and openapi-typescript generates the SPA's types (`frontend/src/api/types.gen.ts`) from it (`pnpm -C frontend generate:api`); wire types are never hand-maintained twice. Check drift by regenerating and running `git diff --exit-code docs/api/openapi.json frontend/src/api/types.gen.ts`.

### Liquibase Migration Conventions
Liquibase alone manages the schema, run by the application at startup. `src/main/resources/db/changelog/db.changelog-master.yaml` includes one directory per year, `changes-<year>/`.

Every schema change is its own file `db-YYYYMMDDHHmm-name.yaml` (kebab-case `name`) whose timestamp is the author's UTC clock (`date -u +%Y%m%d%H%M`), never derived from the existing files, so two feature branches cannot mint the same identifier. A file holds exactly one changeSet, with `id` the filename stem, raw SQL and a rollback; filename order is apply order.

Schema changes use `context: schema`; development data (the seeded accounts) uses `context: dev`. The base configuration pins `spring.liquibase.contexts` to `schema` and the `dev` profile sets `schema,dev`, so dev data reaches no other environment; an empty list would run every changeSet, the dev seed included.

An applied changeSet is never edited: a correction is a new changeSet.

An index on a populated table is built `CONCURRENTLY` in a changeSet with `runInTransaction: false` (a concurrent build cannot run in a transaction), so the table stays writable; its rollback drops it `CONCURRENTLY` too.
