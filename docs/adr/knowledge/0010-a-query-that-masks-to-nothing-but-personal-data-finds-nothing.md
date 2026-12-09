# A query that masks to nothing but personal data finds nothing

`KnowledgeSearch` returns no chunks when the masked query holds nothing but placeholders such as `<PERSON>`, with the spaces and punctuation between them, and does not rank its vector.

The reason is what such a query means once it is masked. Presidio's English model takes a word it does not know for a name, so nonsense ("xqzv purple"), a Polish name and a typo all mask to `<PERSON>`, and the vector of `<PERSON>` lies within the distance threshold (knowledge ADR 0008) of every chunk that mentions a masked person: on gemini-embedding-2 the nearest are at 0.338, under the threshold of 0.36. Every such query found the same four sources, and the knowledge page listed them as "4 sources found". A query that is all personal data cannot be about the knowledge base either, since the corpus was masked the same way (knowledge ADR 0004: a person's name never finds their ticket). "Nothing found" is the honest answer, and the chat's tool already turns it into a fact for the model (knowledge ADR 0006).

## Considered Options

- **Ranking the unmasked query.** This was rejected because it sends the query's personal data to the embedding provider, which knowledge ADR 0004 rules out.
- **A smaller distance threshold.** This was rejected because the masked Polish queries already reach their chunks beyond 0.36 (knowledge ADR 0008); a lower value loses answerable questions to keep out one placeholder.
- **Allow-listing the words Presidio mistakes for names.** This is the fix for the Polish masking that knowledge ADR 0008 leaves open, not for nonsense, which no list covers.

## Consequences

- A query that keeps one word beside the placeholder ("Who is `<PERSON>`?") is ranked as before; only the empty remainder counts.
- The check reads the anonymizer's `<TYPE>` format. A change of operator in `presidio/requests.yaml` changes the masker's version by itself and must change the pattern with it.
