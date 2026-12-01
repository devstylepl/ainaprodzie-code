# Pitfalls

Notes for the trainer: what surprises participants, or the trainer in front of them, and what a lesson can show with it. Each entry says where the code is, so the pitfall can be shown rather than told.

## The agent loop's limits

The tool loop is Spring AI's `ToolCallingAdvisor`, not a loop of the chat's own (chat ADR 0004). Its limits are in `application.yml` and `ChatService.ask`.

### The step limit counts tool calls, not model calls

`spring.ai.tools.limits.max-total-tool-calls: 6` counts the tool calls of one question, however many model calls asked for them. With `on-limit-exceeded: throw` the seventh call ends the turn as `failed` (`ChatStreamTests.theSeventhToolCallOfAQuestionEndsTheStreamWithFailed`).

- The same properties limit one tool: `max-calls-per-tool.searchTickets: 3`, or `max-calls-per-tool-default` for every tool, with `excluded-tools` exempt. A model that repeats one search is the usual case.
- `on-limit-exceeded: return-error-response` lets the model read that the limit was reached and answer with what it has, instead of failing the turn. `ChatService.text` treats the limit's finish reason as an unusable answer, so check what a turn then ends with before switching.

### A timeout on a stream resets on every element

Reactor's `Flux.timeout(Duration)` is an idle timeout: it restarts on each element, so a model that streams a word every second never trips it. The turn's limit is one deadline shared by every element:

```java
var deadline = Mono.delay(turnTimeout).cache();
...
		.chatResponse()
		.timeout(deadline, _ -> deadline)
```

The test that tells the two apart needs a model that keeps streaming (`ScriptedChatModel.untilCancelled`): against a silent model an idle timeout passes too. Without the limit that test would read forever, so it reads under `assertTimeoutPreemptively` (`ChatStreamTests.aTurnPastItsTimeLimitEndsWithTimeoutAndStoresNoTurn`).

### Two timeouts, and retries multiply them

`spring.ai.openai.timeout` (`CHAT_MODEL_TIMEOUT`, 35 s) bounds one model call, and the SDK retries once (`max-retries: 1`). Six tool calls allow up to seven model calls, so without a limit of its own a question could take about eight minutes. `retrofit.chat.turn-timeout` (`CHAT_TURN_TIMEOUT`, 70 s) bounds the whole question. A local model that reasons needs both raised (see the README).

### The deadline cancels the stream, not a tool that is running

When the turn's deadline passes, the model call is cancelled and the conversation remembers nothing of the turn, but a tool already running on another thread finishes. `assignTicket` writes at once, without a confirmation (chat ADR 0011), so a ticket can be assigned after the user read `timeout`. Its `ticketChanged` event finds the stream closed, and the SPA does not refresh the ticket until its next query. A proposed action is safe: it waits for the user's confirmation, which runs without the model (chat ADR 0012).

### The user keeps what has streamed

Tokens that streamed before the deadline stay on screen, and the error with its retry button shows below them. A retry asks the question again from the conversation as it was.

### The turn budget stops tools, never an answer

`retrofit.chat.turn-budget` (`CHAT_TURN_BUDGET`, in US dollars) is the most the model calls of one turn may cost (chat ADR 0023). `TurnBudgetAdvisor`, inside the tool loop, adds up each call's cost, and once the turn has spent its budget it ends the turn as `turn-budget-exceeded` instead of running the tools the model asks for next (`ChatTurnBudgetTests`).

- The cost is LiteLLM's `usage.cost`, and it arrives after the tool calls: the usage rides on a chunk of its own, after the chunk with `finish_reason`. A check at the complete tool call has no cost for that call yet, so the advisor decides when the call's stream ends; Spring AI runs the tools only after that. A test that puts the cost on the tool call's own chunk passes a check that decides too early, so `StubModelServer` streams the usage last, as LiteLLM does.
- The call that gives the answer is never stopped: the answer has reached the user by the time its cost arrives. A turn can therefore go over its budget by the cost of one call.
- A call without a cost counts as zero: a model LiteLLM has no price for (`chat-chaos`, a local model). A LiteLLM upgrade that dropped `usage.cost` would switch the budget off without an error; the evaluation reports' turn cost column would then show zeros.
- Spring AI's aggregated response drops LiteLLM's extra usage fields, so only the chunks carry the cost. `UsageAccumulator` (`spring-ai-client-chat`) does not help: it is a local of `ToolCallingAdvisor` and adds up tokens only.
- The budget is in dollars, not tokens: the same tokens cost several times more on one alias than on another, and a token read from the cache costs less than a fresh one. The default holds for the models `litellm/config.yaml` names; a stronger model under an alias needs a higher `CHAT_TURN_BUDGET`.
- A stopped turn shows a check on every tool that ran: a model call's `tool` events are sent when its stream completes, which the stop replaces with an error, so no `tool` event names a tool call that never ran. The step limit differs: it ends the turn as `failed`, after the tool calls before the seventh have run.
- Budgets above a turn are LiteLLM's: the app key spends at most $1 a day (`litellm/app_key.py`).
