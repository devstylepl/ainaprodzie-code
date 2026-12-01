package app.retrofit.chat;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.messages.part.ReasoningPart;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.model.tool.ToolCallLimitExceededException;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import app.retrofit.organization.Caller;
import app.retrofit.organization.CallerLookup;
import app.retrofit.organization.OrganizationAccess;
import app.retrofit.organization.Team;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import tools.jackson.databind.json.JsonMapper;

/// Answers one question of the signed-in user as a stream of [ChatEvent]s. The model is given the question's prompt
/// variant ([PromptVariants]): the system prompt and the tools of the caller's role, or the read tools alone while
/// support staff have stopped the chat's actions (chat ADR 0022 and 0024). It may call the tools as often as the
/// tool-call limit allows; each call acts as the caller, whose id travels in the question's [ChatTurn] and never
/// through the model (chat ADR 0002). A write tool reports a changed ticket or a proposed action to the turn, beside
/// the tool call events. What the model reasons streams as `reasoning` events (chat ADR 0020).
///
/// The question goes to the model behind a context block (who is signed in, the current time and the interface
/// language), so a variant's system prompt stays the same for every request (chat ADR 0008). The conversation
/// remembers the question without that block and the final answer, and only once the answer is complete: a failed or
/// cancelled turn leaves it as it was (chat ADR 0005). A conversation nobody asks in, or decides a proposed action of,
/// for `retrofit.chat.conversation-idle-timeout` is forgotten as if it were deleted, so the personal data behind its
/// placeholders and in its proposed actions does not stay in the process until a restart.
///
/// A write tool may propose a write instead of performing it; the user's confirmation runs it through [#confirm],
/// without the model, and the decision adds a note to memory for the next turn (chat ADR 0012).
///
/// A turn has one deadline, `retrofit.chat.turn-timeout`, for every model call and tool call together; past it the
/// turn ends as `timeout`, like a model call past the client's timeout. A tool already running is not interrupted.
/// It has one budget too, `retrofit.chat.turn-budget`, for what its model calls cost together: once it is spent, the
/// turn ends as `turn-budget-exceeded` instead of running the tools the model asks for next (chat ADR 0023).
///
/// The model reads the question, the tool results and its memory with the people replaced by the conversation's
/// placeholders, and the user reads the answer with their names (chat ADR 0009). With the switch on, the directory of
/// the people the caller may see is read once per question, and its names stand for the people in the question and in
/// every tool result of the turn.
///
/// The conversation id and the stored `appLlmSpansExported` go into the advisor context too, where Spring AI and
/// [ChatTraceContentFilter] read them for the trace (chat ADR 0007, 0016). No advisor reads memory from it: the memory
/// key also holds the user.
///
/// Every model call of a question carries the prompt's name and version and the conversation id as request metadata,
/// and the caller's id as the request's `user`: LiteLLM's end user, which its spans name and its spend is counted by,
/// and which no provider receives (chat ADR 0015). While the app exports its traces, each also carries the
/// `traceparent` of the question's request, so LiteLLM's spans join the question's trace; [OpenModelCalls] then
/// rewrites it to the model call's own span as the call goes out.
@Service
class ChatService {

	private static final Logger log = LoggerFactory.getLogger(ChatService.class);

	/// The advisor context key that says whether the question's model spans are LLM spans with the calls' tokens.
	static final String LLM_SPANS_EXPORTED = "retrofit_llm_spans_exported";

	/// The advisor context key of the question's system prompt, whose name and version its spans carry.
	static final String PROMPT = "retrofit_prompt";

	/// The observation of a confirmation request.
	private static final String CONFIRMATION = "retrofit.chat.confirmation";

	private final ChatClient chatClient;

	private final PromptVariants variants;

	private final ChatMemory memory;

	private final CallerLookup callers;

	private final OrganizationAccess organizations;

	private final Clock clock;

	private final ChatSettingStore settings;

	private final Tracer tracer;

	private final Propagator propagator;

	private final Duration turnTimeout;

	private final Duration idleTimeout;

	private final BigDecimal turnBudget;

	private final ObservationRegistry observations;

	private final JsonMapper json;

	/// What the process holds of each conversation besides its memory, by its memory key, until it is forgotten.
	private final Map<String, Conversation> conversations = new ConcurrentHashMap<>();

	ChatService(ChatClient chatClient, PromptVariants variants, ChatMemory memory, CallerLookup callers,
			OrganizationAccess organizations, Clock clock, ChatSettingStore settings, Tracer tracer,
			Propagator propagator,
			@Value("${retrofit.chat.turn-timeout}") Duration turnTimeout,
			@Value("${retrofit.chat.conversation-idle-timeout}") Duration idleTimeout,
			@Value("${retrofit.chat.turn-budget}") BigDecimal turnBudget, ObservationRegistry observations,
			JsonMapper json) {
		checkTimeouts(turnTimeout, idleTimeout);
		checkBudget(turnBudget);
		this.chatClient = chatClient;
		this.variants = variants;
		this.memory = memory;
		this.callers = callers;
		this.organizations = organizations;
		this.clock = clock;
		this.settings = settings;
		this.tracer = tracer;
		this.propagator = propagator;
		this.turnTimeout = turnTimeout;
		this.idleTimeout = idleTimeout;
		this.turnBudget = turnBudget;
		this.observations = observations;
		this.json = json;
	}

	static void checkTimeouts(Duration turnTimeout, Duration idleTimeout) {
		if (!turnTimeout.isPositive()) {
			throw new IllegalArgumentException("retrofit.chat.turn-timeout must be positive, was " + turnTimeout);
		}
		// A proposal of the last turn may still wait for its decision until a turn and the time to decide have passed.
		if (idleTimeout.compareTo(turnTimeout.plus(ProposedActions.TIME_TO_DECIDE)) <= 0) {
			throw new IllegalArgumentException("retrofit.chat.conversation-idle-timeout must be longer than "
					+ "retrofit.chat.turn-timeout (" + turnTimeout + ") and the time to decide ("
					+ ProposedActions.TIME_TO_DECIDE + ") together, was " + idleTimeout);
		}
	}

	/// A budget of zero would end every turn at its first tool call.
	static void checkBudget(BigDecimal turnBudget) {
		if (turnBudget.signum() <= 0) {
			throw new IllegalArgumentException("retrofit.chat.turn-budget must be positive, was " + turnBudget);
		}
	}

	/// One question in a conversation, asked in the user interface's `language`, on the page of the ticket
	/// `openTicket` when one was open.
	record Question(UUID callerId, UUID conversationId, InterfaceLanguage language, String text,
			@Nullable String openTicket) {
	}

	/// Who is signed in is resolved here, once for the whole question, before the stream starts: a caller refused by
	/// [CallerLookup] gets an ordinary 401 rather than an `error` event, and the context block and every tool call read
	/// as this caller, so a user disabled mid-question finishes it and is refused the next one (chat ADR 0002).
	Flux<ChatEvent> ask(Question question) {
		var key = key(question.callerId(), question.conversationId());
		var caller = callers.current(question.callerId());
		var current = settings.settings();
		var variant = variants.of(caller, current.actionsStopped());
		var contextBlock = contextBlock(caller, question);
		var people = current.presidioInApp()
				? new PeopleDirectory(organizations.peopleVisibleTo(caller)) : PeopleDirectory.EMPTY;
		var options = modelRequest(question, current, variant.prompt());
		return Flux.defer(() -> {
			var conversation = conversations.compute(key, (_, held) -> {
				if (held == null) {
					return new Conversation(key, memory, clock);
				}
				held.used(clock.instant());
				return held;
			});
			var events = Sinks.many().unicast().<ChatEvent>onBackpressureBuffer();
			var turn = new ChatTurn(caller, conversation, people, current.presidioInApp(), events, turnBudget);
			var text = pageBlock(question) + turn.forModel(question.text());
			var prompt = chatClient.prompt()
					.system(variant.prompt().text())
					.messages(conversation.remembered())
					.user(contextBlock + text)
					.options(options)
					.toolCallbacks(variant.tools())
					.toolContext(turn.toolContext());
			var answer = new Answer(turn);
			var deadline = Mono.delay(turnTimeout).cache();
			var answerEvents = prompt
					.advisors(advisors -> advisors.param(ChatMemory.CONVERSATION_ID, question.conversationId().toString())
							.param(LLM_SPANS_EXPORTED, current.appLlmSpansExported())
							.param(PROMPT, variant.prompt()))
					.stream()
					.chatResponse()
					.timeout(deadline, _ -> deadline)
					.concatMapIterable(response -> events(response, answer))
					.concatWith(Flux.defer(() -> complete(conversation, text, answer)))
					.doFinally(signal -> {
						events.tryEmitComplete();
						conversation.turnEnded();
					})
					.doFirst(conversation::turnStarted);
			return Flux.merge(events.asFlux(), answerEvents);
		}).onErrorResume(failure -> Flux.just(failed(key, failure)));
	}

	/// Runs the proposed action `proposalId` of the caller's conversation, as the caller, without the model. While
	/// support staff have stopped the chat's actions it refuses the proposed action instead and writes nothing; the
	/// switch is read at the click, so a card proposed before the stop is refused too (chat ADR 0022). The
	/// confirmation has a span of its own with the conversation, the operation and the outcome, so a trace shows the
	/// model's proposal and the person's decision; the arguments are a [TraceText], masked like every other (chat ADR
	/// 0007).
	ProposalOutcome confirm(UUID callerId, UUID conversationId, UUID proposalId) {
		var proposals = deciding(callerId, conversationId);
		var observation = Observation.createNotStarted(CONFIRMATION, observations)
				.contextualName("chat confirmation")
				.highCardinalityKeyValue("session.id", conversationId.toString())
				.highCardinalityKeyValue("user.id", callerId.toString());
		var action = proposals == null ? null : proposals.action(proposalId).orElse(null);
		if (action != null) {
			observation.highCardinalityKeyValue("retrofit.chat.operation", action.operation())
					.highCardinalityKeyValue(TraceText.PROPOSAL_ARGUMENTS.key().getKey(), json.writeValueAsString(action));
		}
		return observation.observe(() -> {
			var outcome = proposals == null ? new ProposalOutcome.Expired()
					: confirmUnlessStopped(proposals, callerId, proposalId);
			observation.highCardinalityKeyValue("retrofit.chat.outcome", outcome.type());
			return outcome;
		});
	}

	private ProposalOutcome confirmUnlessStopped(ProposedActions proposals, UUID callerId, UUID proposalId) {
		if (settings.settings().actionsStopped()) {
			return proposals.refuse(proposalId, ProposalOutcome.Refused.ACTIONS_STOPPED);
		}
		return proposals.confirm(callerId, proposalId);
	}

	ProposalOutcome reject(UUID callerId, UUID conversationId, UUID proposalId) {
		var proposals = deciding(callerId, conversationId);
		return proposals == null ? new ProposalOutcome.Expired() : proposals.reject(proposalId);
	}

	/// The proposed actions of the caller's conversation a decision reaches, if the server holds it. Deciding a card is
	/// using the conversation, so it keeps the conversation from idling like a question does (chat ADR 0012).
	private @Nullable ProposedActions deciding(UUID callerId, UUID conversationId) {
		var conversation = conversations.computeIfPresent(key(callerId, conversationId), (_, held) -> {
			held.used(clock.instant());
			return held;
		});
		return conversation == null ? null : conversation.proposals();
	}

	/// Forgets one conversation of the caller; another user's conversation with the same id is a different one.
	void forget(UUID callerId, UUID conversationId) {
		var key = key(callerId, conversationId);
		conversations.computeIfPresent(key, (_, conversation) -> {
			conversation.forget();
			return null;
		});
	}

	/// Forgets every conversation last used, by a question or a decision, `retrofit.chat.conversation-idle-timeout` or
	/// longer before `now`. Its memory is cleared while the map holds its key, so a question arriving meanwhile either
	/// keeps the conversation or starts it afresh, never with the earlier memory and new placeholders.
	void forgetIdle(Instant now) {
		var forgotten = new AtomicInteger();
		conversations.keySet().forEach(key -> conversations.computeIfPresent(key, (_, conversation) -> {
			if (conversation.lastUsed().plus(idleTimeout).isAfter(now)) {
				return conversation;
			}
			conversation.forget();
			forgotten.incrementAndGet();
			return null;
		}));
		if (forgotten.get() > 0) {
			log.info("Forgot {} idle conversations", forgotten.get());
		}
	}

	/// A conversation is forgotten at most a minute after its idle timeout.
	@Scheduled(fixedDelay = 1, timeUnit = TimeUnit.MINUTES)
	void forgetIdleConversations() {
		forgetIdle(clock.instant());
	}

	/// The options of every model call of the question, sent to the stored model with the fields that tell LiteLLM when
	/// it may fall back (chat ADR 0019) and the stored reasoning effort (chat ADR 0020). The `traceparent` is written
	/// here, on the request's thread, where the question's request span is current; the evaluations ask without one
	/// and send none.
	private OpenAiChatOptions.Builder modelRequest(Question question, ChatSettings current, SystemPrompt prompt) {
		var headers = new HashMap<String, String>();
		var span = tracer.currentTraceContext().context();
		if (span != null && current.traceparentSent()) {
			propagator.inject(span, headers, Map::put);
		}
		return OpenAiChatOptions.builder()
				.model(current.model())
				.metadata(Map.of("prompt_name", prompt.name(), "prompt_version", prompt.version(),
						"conversation_id", question.conversationId().toString()))
				.user(question.callerId().toString())
				.customHeaders(headers)
				.reasoningEffort(current.reasoning().effort())
				.extraBody(current.fallback().requestFields());
	}

	/// The memory key: the session's user decides whose conversation a request reaches, never the request alone.
	private static String key(UUID callerId, UUID conversationId) {
		return callerId + ":" + conversationId;
	}

	private String contextBlock(Caller caller, Question question) {
		return """
				<context>
				Signed in: %s
				Current time: %s
				Interface language: %s
				</context>
				""".formatted(signedIn(caller), clock.instant().truncatedTo(ChronoUnit.SECONDS),
				question.language().tag());
	}

	/// Unlike the context block, it stays with the question in memory: it says what "this ticket" meant when the
	/// question was asked, which a later turn on another page still needs (chat ADR 0013).
	private static String pageBlock(Question question) {
		return question.openTicket() == null ? "" : "<page>ticket " + question.openTicket() + "</page>\n";
	}

	private String signedIn(Caller caller) {
		return switch (caller) {
			case Caller.Customer _ ->
				"a customer of the organization " + organizations.visibleTo(caller).getFirst().name();
			case Caller.Support _ -> "support staff in the " + organizations.teamsVisibleTo(caller)
					.stream()
					.filter(Team::member)
					.map(Team::name)
					.findFirst()
					.orElseThrow() + " team";
		};
	}

	/// The events of one chunk of the model's response: its reasoning, which is never held back and never counts as
	/// the answer, then what it adds to the answer. No log line or span of the app holds the reasoning, and the
	/// conversation does not remember it (chat ADR 0020).
	private static List<ChatEvent> events(ChatResponse response, Answer answer) {
		var events = new ArrayList<ChatEvent>();
		var reasoning = reasoning(response);
		if (!reasoning.isEmpty()) {
			events.add(new ChatEvent.Reasoning(reasoning));
		}
		events.addAll(answer.append(text(response)));
		return events;
	}

	private static String reasoning(ChatResponse response) {
		var reasoning = new StringBuilder();
		for (Generation generation : response.getResults()) {
			for (ReasoningPart part : generation.getOutput().getReasoning()) {
				if (part.text() != null) {
					reasoning.append(part.text());
				}
			}
		}
		return reasoning.toString();
	}

	/// The tool loop ends a turn that reaches the tool-call limit with a generation of its own instead of an answer.
	private static String text(ChatResponse response) {
		var text = new StringBuilder();
		for (Generation generation : response.getResults()) {
			if (ToolCallLimitExceededException.FINISH_REASON.equals(generation.getMetadata().getFinishReason())) {
				throw new ChatErrors.UnusableAnswer("The tool-call limit was reached");
			}
			if (generation.getOutput().getText() != null) {
				text.append(generation.getOutput().getText());
			}
		}
		return text.toString();
	}

	/// A conversation forgotten while its answer streamed, deleted or idle, does not remember the turn: its
	/// placeholders are gone, and the next turn would number new values with the ones memory still names.
	private static Flux<ChatEvent> complete(Conversation conversation, String question, Answer answer) {
		if (!answer.started()) {
			throw new ChatErrors.UnusableAnswer("The answer has no letter or digit");
		}
		conversation.remember(List.of(new UserMessage(question), new AssistantMessage(answer.text())));
		return Flux.fromIterable(answer.rest()).concatWith(Flux.just(new ChatEvent.Done()));
	}

	/// Logged once, with the conversation key and the cause as a [RedactedFailure], never with the question or the
	/// answer.
	private static ChatEvent failed(String key, Throwable failure) {
		var code = ChatErrors.code(failure);
		log.warn("Chat answer failed with {} in conversation {}", code, key, RedactedFailure.of(failure));
		return new ChatEvent.Error(code);
	}

	/// The answer so far, as the model wrote it, with the placeholders the user reads as their values (chat ADR 0009).
	/// Text is held back until it has a letter or a digit, so a degenerate answer such as `:` never reaches the user
	/// and ends as `failed`, like an empty one; an unfinished placeholder is held back until its end arrives.
	private static final class Answer {

		private final ChatTurn turn;

		private final StringBuilder text = new StringBuilder();

		private int sent;

		private boolean started;

		Answer(ChatTurn turn) {
			this.turn = turn;
		}

		List<ChatEvent> append(String chunk) {
			text.append(chunk);
			if (!started && text.codePoints().noneMatch(Character::isLetterOrDigit)) {
				return List.of();
			}
			started = true;
			return sendUpTo(Pseudonyms.unfinishedPlaceholderStart(text, sent));
		}

		/// What is still held back, once the answer is complete.
		List<ChatEvent> rest() {
			return sendUpTo(text.length());
		}

		private List<ChatEvent> sendUpTo(int end) {
			if (end <= sent) {
				return List.of();
			}
			var piece = turn.fromModel(text.substring(sent, end));
			sent = end;
			return List.of(new ChatEvent.Token(piece));
		}

		boolean started() {
			return started;
		}

		String text() {
			return text.toString();
		}

	}

}
