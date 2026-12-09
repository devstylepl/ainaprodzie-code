# A result is a close or a loose match, and the page says when even the nearest is loose

Every chunk a search returns carries `match`: `CLOSE` within `retrofit.knowledge.search.close-distance` of the query, `LOOSE` beyond it, up to the distance threshold (knowledge ADR 0008). The knowledge page lists the sources as before and, when the nearest is loose, says above the list "No close match", that these are only the nearest sources; a customer also gets Raise a ticket there. The distance itself still leaves the app nowhere.

The reason is that the threshold is tuned for the model, not for a person. Knowledge ADR 0008 makes it as large as the missing topic allows, because the model can pass over a loosely related chunk. A support agent reading the list cannot: "Gantt chart" found four sources at 0.35 under the same "4 sources found" as a question answered at 0.18, and the order alone said only which was nearest, not whether any was near. Two bands say what a reader needs without a score to interpret.

The close distance is calibrated on the retrieval evaluation's run (knowledge ADR 0007): 0.30 lies above the nearest expected chunk of every English query (0.07 to 0.28) and below the loose results of off-topic queries (0.33 to 0.36). Like the threshold, it belongs to the embedding model and the corpus.

## Considered Options

- **A score on each row.** This was rejected because a cosine distance means nothing to a reader, and a percentage would claim a precision the ranking does not have.
- **Hiding loose matches from the page.** This was rejected because a loose match is often still the best lead, such as the Slack integration for a question about Teams, and the chat reads the same chunks.
- **Marking each loose row.** This was rejected because results come nearest first, so a loose nearest source means every source is loose, while a close one leaves at most the tail loose, which the order already says.
- **The band computed by the SPA from a distance in the response.** This was rejected because the calibration would then live in two places, one of them outside the evaluation that sets it.

## Consequences

- `KnowledgeResult` gains a required `match`, and the chat's sources carry it too, unused there for now.
- A new embedding model needs both values from a new evaluation run. The evaluation does not assert the close distance, so a stale one shows as notes on good answers or none on poor ones, not as a failed run.
- The masked Polish queries that find their chunks reach them at 0.25 to 0.35, so those beyond 0.30 read as loose until the masking handles Polish (knowledge ADR 0004 and 0008).
