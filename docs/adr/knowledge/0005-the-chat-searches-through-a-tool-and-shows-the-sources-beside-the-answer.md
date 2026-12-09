# The chat searches the knowledge base through a tool, and the sources reach the user beside the answer

The chat gives the model a `searchKnowledge(query)` tool. The tool turns the caller from the tool context into an audience (knowledge ADR 0001), so the model never chooses whose knowledge it reads, and it returns at most five chunks within a distance threshold, each with a number, its article's title or its ticket's reference number, its section, its collection and its update date. The model answers from them and cites them by number.

After the tool call the answer stream carries a `sources` event, one more member of chat ADR 0004's union, with the chunks the tool returned, taken before the result is pseudonymized for the model (chat ADR 0009), as chat ADR 0010 does with tickets. The SPA shows them under the answer; an article's links to `/knowledge/:id` and a ticket's to its ticket page. The search is a RETRIEVER span in the chat's traces, with the query, the chunks and their distances, masked like the rest of the trace (chat ADR 0007).

The reason is the chat that already exists: a tool-calling loop that answers "how long has RET-1042 waited?" without knowledge and "how do I change the plan?" without tickets. A tool lets the model decide when knowledge is needed, its query shows up in the `tool` event and in the trace, and an evaluation can check it was called and with what. The sources come from the tool's own result, so the model cannot misquote a title or a date.

## Considered Options

- **Spring AI's retrieval advisor** (`QuestionAnswerAdvisor` or `RetrievalAugmentationAdvisor`), which searches before every question and puts the chunks into the prompt. This was rejected because every ticket question would pay for a search and carry chunks it does not need, and the search would be invisible in the conversation the lesson shows.
- **The model lists its sources in the answer.** This was rejected for the reason chat ADR 0010 gives for tickets: a fact the model retypes is a fact it can misstate.
- **Whole articles instead of sections.** This was rejected because a long article buries the one relevant section and spends tokens on the rest.
