# The app settles superseded sources, and the model names missing and conflicting ones and a failed search

Three kinds of bad source, and a search that fails, are handled where they can be decided:

- **Superseded.** An article names the article it replaces in `supersedes`. The search drops the superseded article in SQL (knowledge ADR 0002), so the model never reads it. The article is flagged only while an article that supersedes it has chunks: when the new article cannot be embedded, the old one stays findable, so the topic keeps an article. The import sets the flags before the embedding and again after it, and an article it embeds again gets its flag as it is stored: an old article is findable from the moment its replacement loses its chunks, and stays hidden while the replacement has them.
- **Missing.** When no chunk is within the distance threshold, the tool says in so many words that nothing relevant was found, rather than returning an empty list. The system prompt tells the model to say it does not know and not to answer from its own training. The customer's prompt variant, the one with `raiseTicket` (chat ADR 0024), adds an offer to raise a ticket, which then waits for the user's confirmation (chat ADR 0012).
- **Unavailable.** When the search fails, as when the embedding model cannot be reached, no source was read. The tool's result says that the knowledge base could not be searched and tells the model what to tell the user: that it cannot search right now, with no answer from its own training and no claim that the knowledge base lacks one. The instruction is in the tool's result and not in the system prompt: a model reads the tool's result only after a search has failed, so no other answer changes with it.
- **Conflicting without a declaration.** Two sources that disagree, such as an article and an older ticket's resolution, both reach the model with their update dates. The system prompt tells it to prefer the newer source, to say that the sources disagree, and to cite both.

The reason is the line between what data can decide and what needs judgement. A replacement someone declared is a fact, so the app applies it and no prompt can bring the old article back. A disagreement nobody declared can only be read, so the model reads it, and its job is to show the user the conflict rather than to hide it. A search that failed is a fact too, about the app and not about a source: the app states it in the tool's result, and the model's job is to pass it on.

## Considered Options

- **Detecting conflicts with a model at import.** This was rejected because it costs a model call per pair of similar chunks, its verdict changes between runs, and it would still need a person to decide which source is right.
- **Excluding articles older than a given age.** This was rejected because an old article is not a wrong one; only a newer article that replaces it says so.
- **A similarity threshold enforced only by the prompt** ("ignore chunks that do not answer the question"). This was rejected because a model given five loosely related chunks tends to answer from them; a threshold in the search makes "nothing found" a fact the model is handed.
- **A rule for the failed search in the system prompt**, beside the rule for the missing source. This was rejected because every question would carry it, and every evaluation case would be measured again, for an outage few questions meet. Told only that the knowledge base could not be searched, Gemini Flash-Lite followed the rule for the missing source in 4 of 20 answers: "I do not know" and the offer of a ticket, as if the knowledge base had been searched. With the instruction it did so in none of 10, and Claude Haiku in none with or without it.

## Consequences

- The threshold is a number calibrated on the retrieval evaluation's dataset (knowledge ADR 0007 and 0008), and it changes together with the embedding model.
