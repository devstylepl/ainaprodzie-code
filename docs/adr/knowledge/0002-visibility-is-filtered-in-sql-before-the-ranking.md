# Visibility is filtered in SQL before the ranking

Chunks live in a table of the knowledge base's own, created by Liquibase, and are searched with hand-written SQL on `JdbcClient` (ADR 0005) using pgvector's cosine distance. A chunk's visibility and organization are ordinary columns. The audience (knowledge ADR 0001) becomes a `WHERE` clause of the same query that orders by distance and takes the top results, so a chunk the audience may not read is never a candidate: a customer of Acme Corp searches public chunks and Acme Corp's, support staff search everything. The same clause drops superseded articles (knowledge ADR 0006). From Spring AI the knowledge base uses only the `EmbeddingModel`.

The reason is the lesson on isolation. A visibility rule that sits in columns and one `WHERE` can be read in the query, indexed, and pinned by a regular test that needs no model (knowledge ADR 0007). The search returns the nearest chunks the audience may read, so a customer whose question is closest to another organization's ticket still gets the best of their own.

## Considered Options

- **Spring AI's `PgVectorStore`** with the visibility in the document metadata and a filter expression. This was rejected because the metadata is a JSON column the store's filter language translates into a JSON path, so the rule the lesson is about would hide in a library's translation. The store also creates its own schema, beside Liquibase, and brings a second data-access style next to ADR 0005.
- **Filtering after the ranking**: take the top results, then drop what the audience may not read. This was rejected because the top results may all belong to other organizations, leaving the customer with nothing although relevant chunks of their own exist, and because a forgotten filter leaks instead of failing.
- **PostgreSQL row-level security.** It would enforce the rule below the query, but the app connects as one database role, so every transaction would have to set the audience first. One `WHERE` and a test that pins it teach the same rule with less machinery.

## Consequences

- A filtered query on an HNSW index can return fewer rows than asked for, because the index scan stops before the filter has seen enough candidates. The search turns on pgvector's iterative index scans in relaxed order, so the scan continues until the filter has passed enough rows and returns them only roughly by distance. Strict order was rejected: pgvector gives relaxed order the better recall, and a customer's filter is where the scan has to go furthest.
- The outer query sorts again, by `distance + 0`. Since PostgreSQL 17 the planner takes a CTE's order as given and drops an outer sort by the same expression, so `ORDER BY distance` sorts nothing. The sort orders the rows the scan returned; which rows those are stays the index's approximation, and a nearer chunk the scan had not reached when the limit was met stays out. No fixture is known to produce a wrong order, so a test in `KnowledgeSearchTests` reads the plan with sequential scans off and finds the sort above the scan of the vector index.
- With the demo corpus of about a hundred chunks PostgreSQL reads the table sequentially and sorts exactly inside the CTE. With sequential scans off the plan scans the vector index instead.
- Each chunk stores the name of the embedding model that made its vector, so vectors of two models are never compared (knowledge ADR 0004).
