# Retrieval is scored over the dataset, and the distance threshold is the largest that leaves the missing topic empty

`KnowledgeRetrievalEval` (knowledge ADR 0007) scores recall at five and the mean reciprocal rank over its whole dataset, and fails when either falls below a threshold set in the evaluation, about one miss under the scores of the run that calibrated it. A chunk counts as found only when the search returns it: among the first five and within the distance threshold, as the chat's tool receives it.

This departs from chat ADR 0003, which rejects a pass rate for the chat. The reason is what is measured. A ranking is good or bad over a set of queries: a query whose chunk comes second is not a failure, and a query whose chunk drops out is one point of recall among 28, not a red case. And unlike an answer, a ranking repeats: with a fixed corpus, fixed chunking and a fixed embedding model, two runs on gemini-embedding-2 gave the same distances to the third decimal, so a threshold on the scores does not flicker the way a pass rate over model answers would.

The search's distance threshold, `retrofit.knowledge.search.max-distance`, is calibrated by the same run: the largest hundredth below the nearest chunk to any question on the topic the corpus deliberately leaves out (offline use of the mobile apps). The threshold exists so that "nothing found" is a fact handed to the model (knowledge ADR 0006), and the missing topic is the one query whose right result is known to be empty. Below that bound a larger threshold is better, because the model can still pass over a loosely related chunk, but it can never use one the search dropped. On gemini-embedding-2 the nearest chunk to the missing topic lies at 0.364, so the threshold is 0.36.

## Considered Options

- **A case per query, as the chat's evaluations are.** This was rejected for the reasons above: it would fail the build on a chunk ranked second, and report as cases what is a property of the set.
- **A threshold between the farthest answering chunk and the nearest chunk to the missing topic.** This was rejected because on this corpus the two overlap: masked Polish queries reach their chunks at 0.38 to 0.44, beyond the missing topic's 0.364, so any value that keeps them lets the missing topic through.
- **An LLM judge of relevance instead of expected chunks.** Rejected in knowledge ADR 0007: the expected chunks are known, so the comparison is exact and free.

## Consequences

- The threshold belongs to the embedding model and the corpus. A new model, new chunking or a changed article means a new run and, when the report says so, a new value. A stale threshold shows up as a failed run, because the evaluation asserts that the missing topic finds nothing within the configured value.
- The margin is thin: 0.004 between the threshold and the nearest off-topic chunk.
- The questions in Polish pay for the masking. Presidio's English model tags Polish words as people ("Jak zmienić" becomes `<PERSON>`), so 4 of the 10 answerable Polish queries miss, three of them with their chunk ranked first or second but beyond the threshold; unmasked, the same queries find their chunks within it. The report shows each query as it was masked, so the cost stays visible until the masking handles Polish (knowledge ADR 0004).
- The chat does not send Polish queries. The system prompt and the `searchKnowledge` tool's description tell the model to write the query in English, the corpus's language, whatever language the user writes in, and to answer in the user's language as before (knowledge ADR 0005). Every miss of the dataset is a masked Polish query, and the recall at five over it is 0.857 masked against 0.964 unmasked, so the chat's searches take the path that loses nothing to the masking; the Polish queries stay in the dataset for the search callers that do not go through a model, such as the knowledge page.
