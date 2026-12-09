package app.retrofit.chat;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;

import app.retrofit.knowledge.KnowledgeResult;
import app.retrofit.organization.Caller;
import app.retrofit.ticket.TicketSummary;
import reactor.core.publisher.Sinks;
import tools.jackson.databind.json.JsonMapper;

/// One question's turn, as its tools and [ToolCallEventsAdvisor] see it: the signed-in user the tools act as, looked
/// up once when the question arrived and never named by the model (chat ADR 0002), the conversation with its
/// placeholders (chat ADR 0009) and proposed actions (chat ADR 0012), and the events the user reads beside the answer
/// (chat ADR 0004, 0010, knowledge ADR 0005). Its id tells the proposed actions of this turn from those of earlier
/// ones. [ChatService] creates it and puts it into the tool context, where the advisor finds it too, through the
/// request's options.
///
/// Every text crosses between the model and the people's names here: [#forModel(String)] for what the model reads,
/// the question and the tool results, and [#fromModel] for what it wrote, which the user reads. Whether a person
/// gets a placeholder in this question (chat ADR 0018) is decided here; [ChatService] only spares the read of a
/// directory that no text would be matched against.
///
/// It numbers the tool calls (chat ADR 0010): each tool built by [#tool] counts its call before it runs, and Spring
/// AI runs the calls in the order the advisor reports them, so a call's number is the position of its `tool` event,
/// and a tool sends the tickets and the sources it returned under the number of the call that is running. The sources
/// are numbered through the whole turn, from 1, so a citation names one source even when the model searched twice.
///
/// It adds up what its model calls cost against the turn budget (chat ADR 0023): [TurnBudgetAdvisor] reports each
/// call's cost and ends the turn once [#budgetSpent], and the turn's span carries both numbers.
final class ChatTurn {

	private static final String KEY = "retrofit.chat.turn";

	private static final Logger log = LoggerFactory.getLogger(ChatTurn.class);

	private final Caller caller;

	private final Conversation conversation;

	private final UUID id = UUID.randomUUID();

	private final PeopleDirectory people;

	private final boolean protectsPersonalData;

	private final Sinks.Many<ChatEvent> events;

	private final AtomicInteger calls = new AtomicInteger();

	private final AtomicInteger sources = new AtomicInteger();

	private final BigDecimal budget;

	private final AtomicReference<BigDecimal> cost = new AtomicReference<>(BigDecimal.ZERO);

	/// `protectsPersonalData` false gives no person a placeholder (chat ADR 0018).
	/// `people` are the people the caller may see, whom a placeholder stands for wherever the model reads them.
	/// `budget` is the most the turn's model calls may cost, in US dollars (chat ADR 0023).
	ChatTurn(Caller caller, Conversation conversation, PeopleDirectory people, boolean protectsPersonalData,
			Sinks.Many<ChatEvent> events, BigDecimal budget) {
		this.caller = caller;
		this.conversation = conversation;
		this.people = people;
		this.protectsPersonalData = protectsPersonalData;
		this.events = events;
		this.budget = budget;
	}

	static ChatTurn of(ToolContext toolContext) {
		return required(find(toolContext.getContext()));
	}

	/// The turn in the tool context of the request's options.
	static ChatTurn of(ChatClientRequest request) {
		return required(find(request));
	}

	/// The turn in the tool context of the request's options, or none, for a reader that must not fail the request it
	/// reads, such as a trace.
	static @Nullable ChatTurn find(ChatClientRequest request) {
		return request.prompt().getOptions() instanceof ToolCallingChatOptions options
				? find(options.getToolContext()) : null;
	}

	private static @Nullable ChatTurn find(@Nullable Map<String, Object> toolContext) {
		return toolContext != null && toolContext.get(KEY) instanceof ChatTurn turn ? turn : null;
	}

	private static ChatTurn required(@Nullable ChatTurn turn) {
		if (turn == null) {
			throw new IllegalStateException("The tool context carries no " + KEY);
		}
		return turn;
	}

	/// `tool` as the model calls it in a turn: counted before it runs, a call whose arguments cannot be bound
	/// included, and with its arguments and result going through the conversation's placeholders.
	static ToolCallback tool(ToolCallback tool, JsonMapper json) {
		return new Counting(new PseudonymizingToolCallback(tool, json));
	}

	/// The tool context that carries this turn.
	Map<String, Object> toolContext() {
		return Map.of(KEY, this);
	}

	Caller caller() {
		return caller;
	}

	UUID id() {
		return id;
	}

	/// A text as the model reads it, the question or a text of a tool result: with the people the conversation and
	/// the directory know as placeholders, when the question protects personal data. A text that only looks like a
	/// placeholder gets one of its own either way, so [#fromModel] never takes it for a person (chat ADR 0009).
	String forModel(String text) {
		var pseudonyms = conversation.pseudonyms();
		return protectsPersonalData ? pseudonyms.pseudonymize(text, people) : pseudonyms.pseudonymizeLookalikes(text);
	}

	/// The texts of a tool result as the model reads them, with `named`, the people the result names in its own
	/// fields, as persons when the question protects personal data.
	List<String> forModel(List<String> texts, Collection<PseudonymizingToolCallback.Named> named) {
		if (protectsPersonalData) {
			var pseudonyms = conversation.pseudonyms();
			// Those with an id first: a name without one is the one person known by it.
			named.stream().filter(person -> person.id() != null)
					.forEach(person -> pseudonyms.person(person.id(), person.name()));
			named.stream().filter(person -> person.id() == null)
					.forEach(person -> pseudonyms.personNamed(person.name(), people));
		}
		return texts.stream().map(this::forModel).toList();
	}

	/// The person `id`, whom a tool result names `name`, as the model reads them: their placeholder when the question
	/// protects personal data, and their name otherwise.
	String forModel(UUID id, String name) {
		return protectsPersonalData ? conversation.pseudonyms().person(id, name) : name;
	}

	/// A text the model wrote, as the user reads it and as a tool gets it in its arguments: with the value of every
	/// placeholder the conversation gave out, whether this question protects personal data or an earlier one did.
	String fromModel(String text) {
		return conversation.pseudonyms().restore(text);
	}

	/// The person a text the model wrote stands for, when it is the placeholder of one the conversation knows by id:
	/// in both states of the switch, as [#fromModel].
	@Nullable UUID personBehind(String text) {
		return conversation.pseudonyms().personBehind(text);
	}

	/// The model began to write a tool call, the `ordinal`-th of the response it is streaming, counted from 0. The
	/// calls of the earlier responses have all run, so they give the number of the response's first call.
	void toolStarted(String tool, int ordinal) {
		send(new ChatEvent.ToolCallStarted(tool, calls.get() + ordinal));
	}

	void toolCalled(ChatEvent.ToolCall call) {
		send(call);
	}

	/// The tickets the running tool call returned.
	void tickets(List<TicketSummary> tickets, @Nullable TicketListQuery query) {
		send(new ChatEvent.Tickets(calls.get() - 1, tickets, query));
	}

	/// Sends `found` and returns the number of its first source; the others follow in order.
	int sources(List<KnowledgeResult> found) {
		var first = sources.getAndAdd(found.size()) + 1;
		send(new ChatEvent.Sources(calls.get() - 1, first, found));
		return first;
	}

	/// Proposes `action`, which `write` performs once the user confirms it, and shows it to the user (chat ADR 0012).
	/// It goes to the conversation the turn started in even if that has since been forgotten, so nobody can reach it
	/// and it answers expired.
	void propose(ProposedAction action, ProposedActions.Write write) {
		send(conversation.proposals().propose(id, action, write));
	}

	/// A write changed the ticket `reference`, so the SPA reads it again.
	void ticketChanged(String reference) {
		send(new ChatEvent.TicketChanged(reference));
	}

	/// A model call of the turn cost `dollars`, as LiteLLM priced it.
	void spent(BigDecimal dollars) {
		cost.accumulateAndGet(dollars, BigDecimal::add);
	}

	/// What the turn's model calls have cost so far, in US dollars.
	BigDecimal cost() {
		return cost.get();
	}

	BigDecimal budget() {
		return budget;
	}

	/// The turn's model calls have cost its budget or more.
	boolean budgetSpent() {
		return cost().compareTo(budget) >= 0;
	}

	/// A client that left cancels the sink, and its events have nowhere to go; any other refusal loses what the event
	/// would have shown beside the answer.
	private void send(ChatEvent event) {
		var result = events.tryEmitNext(event);
		if (result.isFailure() && result != Sinks.EmitResult.FAIL_CANCELLED) {
			log.warn("A {} event was not sent to the chat: {}", event.type(), result);
		}
	}

	private static final class Counting implements ToolCallback {

		private final ToolCallback tool;

		Counting(ToolCallback tool) {
			this.tool = tool;
		}

		@Override
		public ToolDefinition getToolDefinition() {
			return tool.getToolDefinition();
		}

		@Override
		public ToolMetadata getToolMetadata() {
			return tool.getToolMetadata();
		}

		@Override
		public String call(String toolInput) {
			return tool.call(toolInput);
		}

		@Override
		public String call(String toolInput, ToolContext toolContext) {
			of(toolContext).calls.incrementAndGet();
			return tool.call(toolInput, toolContext);
		}

	}

}
