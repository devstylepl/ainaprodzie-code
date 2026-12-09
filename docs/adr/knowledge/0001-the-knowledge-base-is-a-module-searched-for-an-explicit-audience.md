# The knowledge base is a module searched for an explicit audience

The knowledge base lives in its own package `app.retrofit.knowledge` and in `frontend/src/features/knowledge`, with its own changelog files and i18n bundle. Its one public entry point for reading is `KnowledgeSearch.search(query, audience)`. The audience is a sealed type, `Support` or `Customer(organizationId)`, and the search never reads the session or a user id: what a search may return depends only on the audience. The chat's tool turns the signed-in caller into an audience (knowledge ADR 0005), and lesson 4's triage names its audience itself.

The dependency runs one way, as chat ADR 0001 sets it for the chat: the chat calls the knowledge base, the knowledge base reads tickets, and nothing in the base imports from it. The app has to build and run with the knowledge base removed, and with the chat removed while the knowledge base stays. The knowledge base's footprint is its own folders plus these seams:

- the `pgvector/pgvector` image instead of `postgres` in `compose.yaml` and in the Testcontainers context, and the `vector` extension created by the knowledge base's own changelog
- the `embedding` alias in `litellm/config.yaml` (knowledge ADR 0004)
- the knowledge keys in `application.yml`
- the `personaldata` package with its `retrofit.presidio` keys, the Presidio client the knowledge base shares with the chat (knowledge ADR 0009), which goes away with the last of the two
- the navigation entry and the `/knowledge` routes in the SPA's `AppShell` and router
- support staff's Find similar in the knowledge base link in the ticket page's conversation, `KnowledgeSearchLink`, which opens the search with the ticket's title and its reference, so the results and articles lead back to the ticket
- the ticket page's way back, `KnowledgeBack`, which puts Back to results (and back to the ticket the search began from) in place of All tickets when a search's results opened the ticket, and is All tickets otherwise
- the shared `Prose` (`frontend/src/components/ui/prose.tsx`), the styling of rendered Markdown that the article page shares with the chat's answers
- the i18n bundle registration, and the bundle in the en/pl key-parity test
- a system read on `TicketQueries` of every resolved and closed ticket with a resolution, with no caller, for the import (knowledge ADR 0003)
- a system read on `OrganizationAccess` of every organization, with no caller, through which the import finds the organization an article names

The reason is the lesson's outcome: a knowledge base prepared for a process agent. Triage runs without a session, so a search that resolved the caller itself would have to invent one, and a search keyed by a user would make the knowledge base depend on `organization`'s `CallerLookup` only to throw the user away again. An explicit audience also lets a test or an evaluation case state whom it searches for in one value.

## Considered Options

- **The knowledge base inside the chat package.** This was rejected because triage would then import the chat, or copy its search.
- **A search keyed by the caller's id**, as `TicketQueries` is. This was rejected for the reasons above: the result depends on the audience, not on the person, and the process agent has no person.

## Consequences

- The import's system read is the first `TicketQueries` method without a caller, so it does not filter by visibility. The knowledge base copies the ticket's organization onto the ticket's chunk instead, and enforces it in its own search (knowledge ADR 0002). ADR 0001 keeps the rule in one place to avoid a copy that drifts; this copy is a single column taken from the ticket at import, and the isolation test (knowledge ADR 0007) guards it.
