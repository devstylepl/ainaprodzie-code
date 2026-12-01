# Documentation Index

The map of the project's documents: each line says when to open a file. The rules are in the files, so before changing code open every file whose line matches the task.

## Product

| Read | When |
|---|---|
| [requirements.md](../../requirements.md) | asking what the app must do, on `master` and on each lesson branch (`BRANCHES.md`) |
| [DESIGN.md](../../DESIGN.md) | changing the UI: read the sections the change touches and update them with it |
| [GLOSSARY.md](../../GLOSSARY.md) | naming anything: code, API, UI copy, tickets, commit messages |

## Architecture Decisions

In `docs/adr/`: one decision per record, with its reason and the alternatives rejected. Follow the records of the area you change; a task that conflicts with one goes to the user. A lesson branch adds its feature's decisions in a subdirectory with its own numbering (`docs/adr/chat/` from `lesson-0`).

| Read | When the change touches |
|---|---|
| [0001](../../docs/adr/0001-ticket-visibility-in-one-read-service.md) | reading tickets: visibility, the SLA, `TicketQueries` |
| [0002](../../docs/adr/0002-ticket-writes-go-through-one-command-service.md) | writing tickets: a command, the support field edit, `TicketCommands` |
| [0003](../../docs/adr/0003-conflicts-by-version-and-retries-by-shape.md) | conflicts, the ticket's version, retries, `Idempotency-Key` |
| [0004](../../docs/adr/0004-ticket-lifecycle.md) | a ticket's status, who may close or edit it, what a comment changes |
| [0005](../../docs/adr/0005-hand-written-sql-and-a-ticket-record-for-writes.md) | data access, SQL, the `Ticket` record |

## Standards

In `.maister/docs/standards/`. They are team decisions; a task that conflicts with one goes to the user.

| Read | When the change touches |
|---|---|
| [global/coding-style.md](standards/global/coding-style.md) | any code: names, formatting, dead code, duplication, a membership test on a nullable value |
| [global/commenting.md](standards/global/commenting.md) | a comment |
| [global/conventions.md](standards/global/conventions.md) | the documents a change updates, the target branch, a commit or PR title, configuration, a dependency |
| [global/error-handling.md](standards/global/error-handling.md) | a refusal, a problem+json response, a message the user reads |
| [global/minimal-implementation.md](standards/global/minimal-implementation.md) | an option, an abstraction or a stub with no caller yet |
| [global/validation.md](standards/global/validation.md) | validating input, a business rule, text the user wrote |
| [frontend/accessibility.md](standards/frontend/accessibility.md) | a control, a form, focus, contrast, headings, ARIA |
| [frontend/components.md](standards/frontend/components.md) | building, reusing or changing a component |
| [frontend/css.md](standards/frontend/css.md) | styling, a form row, a table, geometry that depends on state, a layout checked with the chat open and closed |
| [frontend/design-system.md](standards/frontend/design-system.md) | tokens, colours, fonts, a `components/ui` primitive |
| [frontend/responsive.md](standards/frontend/responsive.md) | breakpoints, container queries (the docked chat narrows a component), phone widths, touch targets |
| [frontend/spa-architecture.md](standards/frontend/spa-architecture.md) | routing, i18n, server state, URL state, generated API types |
| [backend/api.md](standards/backend/api.md) | an endpoint, a status code, an OpenAPI schema |
| [backend/architecture.md](standards/backend/architecture.md) | a package, authentication, the contract, a Liquibase changeset |
| [backend/java.md](standards/backend/java.md) | Java language features, `///` comments, nullness |
| [backend/models.md](standards/backend/models.md) | a table, a column, a constraint, an index |
| [backend/queries.md](standards/backend/queries.md) | SQL, `timestamptz`, a transaction |
| [testing/test-infrastructure.md](standards/testing/test-infrastructure.md) | test setup, an application context, a test on the shared database (rows outlive their test), the evaluations' database, the contract export and drift check, frontend tooling |
| [testing/test-writing.md](standards/testing/test-writing.md) | writing or reviewing a test, a sentence the server builds for the model |

A document added, removed or renamed changes its line here in the same change; a change inside a document needs none.
