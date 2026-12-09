# Personal data is masked by one Presidio client that the chat and the knowledge base share

Presidio's client lives in its own package, `app.retrofit.personaldata`. It is the `PersonalDataMasker` that masks the chat's traces (chat ADR 0007) and every text the knowledge base embeds (knowledge ADR 0004). The chat and the knowledge base both depend on it, and it depends on neither, so the knowledge base still never imports from the chat (knowledge ADR 0001). Its keys are `retrofit.presidio.analyzer-url` and `anonymizer-url`, and the regular tests share one stub of it, `StubPersonalDataMasker`.

The reason is the drift the two copies showed within one lesson. The knowledge base first kept a client of its own, because it could not depend on the chat's. The copy waited 5 seconds where the chat waits 2. It had no allow-list for ticket references, so a resolved ticket's `RET-1048` was embedded as `<PERSON>`. And it gained a failure for Presidio's HTTP status that the chat's copy lacked. Each fix to the masking, such as the Polish names knowledge ADR 0008 leaves open, would have had to land twice. Lesson 4's triage would have been a third caller.

## Considered Options

- **A client per feature**, as the knowledge base started. This was rejected for the drift above.
- **The client in `platform`.** This was rejected because `platform` belongs to `master`, which knows nothing about AI, and Presidio is a service only the lessons run.
- **A thin interface of each feature's own over the shared client.** This was rejected because the knowledge base's `TextMasker` had exactly the chat's `mask` and nothing else, so it would be a second interface with one adapter behind it.
- **The package on `lesson-1`, where the chat first called Presidio.** This was rejected because there it would have one caller for two lessons. The lesson that brings the second caller is the one that shows why the package exists.

## Consequences

- The package belongs to the footprint of both the chat (chat ADR 0001) and the knowledge base (knowledge ADR 0001): it goes away with the last of them. Its keys have no defaults, like the datasource, so an app with neither would still ask for Presidio until the package is removed too.
- The knowledge base masks as the chat does: with the chat's timeout of 2 seconds per text, its email pattern and its allow-list of ticket references.
- The masker names its version, which the knowledge base takes into every source's content hash (knowledge ADR 0004), so a fix to the masking lands once and re-embeds the corpus on the next import.
- A regular test that tells the stub to mask a word changes what the chat's traces and the knowledge base's embeddings see alike. A test that needs the knowledge base unavailable while the chat works makes the embedding model fail instead of the masker.
