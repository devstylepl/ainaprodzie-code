# Text is masked before it is embedded, through one alias of 768 dimensions

The knowledge base embeds through the LiteLLM alias `embedding` (chat ADR 0002), which the committed `config.yaml` points at `gemini/gemini-embedding-2` with `dimensions: 768`; the vector column is `vector(768)` with an HNSW index on cosine distance. A commented entry serves a local Ollama model of the same dimension, because participants on Anthropic have no embedding model from their provider (training ADR 0002). Moving to another model is a new entry under the same alias and a re-import, because every chunk names the model that embedded it (knowledge ADR 0002).

Before any text is embedded, a chunk at import and a query at search, Presidio masks its personal data by type, such as `<PHONE_NUMBER>`, through the client that masks the traces (chat ADR 0007, knowledge ADR 0009). The chunk keeps its original text for display and for the model, which reads it through the chat's pseudonyms (chat ADR 0009). When Presidio does not answer, the import leaves the source to its next run and the search fails; neither embeds unmasked text. LiteLLM's Presidio guardrail on the `embedding` alias is the second layer, as on the chat's (chat ADR 0009): it masks the pattern data the app missed before the text reaches the provider. When it cannot ask Presidio, LiteLLM refuses the text with a 500, or with a 400 when Presidio's answer cannot be read; `MaskedEmbedding` tells that 400 from a refused text by its message, and treats it as the outage it is.

Both happen in one place, `MaskedEmbedding`: the search and the import hand it their texts and get back the masked texts with their vectors, a refusal of the texts, or a failure that names Presidio or LiteLLM and never the texts. It is the only code that tells a refused text (LiteLLM's 400, 413 or 422) from an outage. A source's content hash takes in the embedding's version, the model together with the masker's version, so a change to the masking, such as the Polish names knowledge ADR 0008 leaves open, embeds the corpus again. A search still compares chunks by the model alone, because a vector of the old masking lies in the same space.

The reason is the training's promise that personal data is protected before it leaves the app, and an embedding provider is outside the app as much as a chat model is. The type alone is enough, because nothing is ever restored from a vector.

## Considered Options

- **Embedding the text as it is.** This was rejected because resolved tickets carry customers' names and phone numbers, and the embedding call would send them to the provider.
- **The chat's numbered pseudonyms.** They exist so the model can tell two people apart and the user can read the names back; neither applies to a vector, and a pseudonym's number is local to one conversation.
- **Hashing the masked text instead of a masking version.** This was rejected because the import would have to mask the whole corpus through Presidio on every run, every five minutes, to learn that nothing changed, and removals and superseded flags, which need no Presidio, would stop whenever it is down.
- **The model's full 3072 dimensions.** This was rejected because pgvector's HNSW index takes at most 2000 dimensions of `vector`, and at the size of the corpus 768 dimensions lose almost nothing while sharing one size with the local alternative.

## Consequences

- A search by a person's name does not find their ticket, because the name was masked on both sides. Finding tickets by person is the ticket search's job, not the knowledge base's.
- Presidio is on the search's path, so a Presidio outage makes the knowledge base unavailable, as it makes the chat, whose gateway guardrail fails closed (chat ADR 0017).
- `PresidioMasker`'s version is the hash of `presidio/requests.yaml`, computed as the chat's system prompt's version is (chat ADR 0008). The file holds what the masker asks Presidio for (the entities, the recognizers, the allow-list, the language and the anonymizer's operator) and the Presidio release it runs against, whose models find differently, so a change to any of them embeds the corpus again by itself. A comment-only edit does too, which costs one import and never leaves vectors of the old masking behind. A test holds the Presidio images of `compose.yaml` to the file's release.
