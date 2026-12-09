package app.retrofit.chat;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonProperty;

import app.retrofit.knowledge.KnowledgeResult;
import app.retrofit.ticket.TicketSummary;
import io.swagger.v3.oas.annotations.media.DiscriminatorMapping;
import io.swagger.v3.oas.annotations.media.Schema;

/// One event of a streamed answer (chat ADR 0004): `reasoning` for each piece of the model's reasoning (chat ADR
/// 0020), `toolStarted` when the model begins to write a tool call, `tool` when it calls the tool, `tickets` when a
/// tool returned tickets (chat ADR 0010), `sources` when a search of the knowledge base found chunks (knowledge ADR
/// 0005), `ticketChanged` when a tool has changed a ticket, `confirmation` when a tool has proposed a write the user
/// confirms (chat ADR 0012), `token` for each piece of the answer, then `done`, or `error` in its place. The SSE event
/// name and the `type` property are the same word.
@Schema(name = "ChatEvent", discriminatorProperty = "type",
		oneOf = { ChatEvent.Reasoning.class, ChatEvent.ToolCallStarted.class, ChatEvent.ToolCall.class,
				ChatEvent.Tickets.class, ChatEvent.Sources.class, ChatEvent.Token.class, ChatEvent.Done.class,
				ChatEvent.Error.class, ChatEvent.TicketChanged.class, ChatEvent.Confirmation.class },
		discriminatorMapping = {
				@DiscriminatorMapping(value = ChatEvent.REASONING, schema = ChatEvent.Reasoning.class),
				@DiscriminatorMapping(value = ChatEvent.TOOL_STARTED, schema = ChatEvent.ToolCallStarted.class),
				@DiscriminatorMapping(value = ChatEvent.TOOL, schema = ChatEvent.ToolCall.class),
				@DiscriminatorMapping(value = ChatEvent.TICKETS, schema = ChatEvent.Tickets.class),
				@DiscriminatorMapping(value = ChatEvent.SOURCES, schema = ChatEvent.Sources.class),
				@DiscriminatorMapping(value = ChatEvent.TOKEN, schema = ChatEvent.Token.class),
				@DiscriminatorMapping(value = ChatEvent.DONE, schema = ChatEvent.Done.class),
				@DiscriminatorMapping(value = ChatEvent.ERROR, schema = ChatEvent.Error.class),
				@DiscriminatorMapping(value = ChatEvent.TICKET_CHANGED, schema = ChatEvent.TicketChanged.class),
				@DiscriminatorMapping(value = ChatEvent.CONFIRMATION, schema = ChatEvent.Confirmation.class) })
sealed interface ChatEvent {

	String REASONING = "reasoning";

	String TOOL_STARTED = "toolStarted";

	String TOOL = "tool";

	String TICKETS = "tickets";

	String SOURCES = "sources";

	String TOKEN = "token";

	String DONE = "done";

	String ERROR = "error";

	String TICKET_CHANGED = "ticketChanged";

	String CONFIRMATION = "confirmation";

	/// The discriminator, which is also the SSE event name.
	String type();

	/// The next piece of the model's reasoning, as the provider wrote it. Consecutive ones form one block, which any
	/// other event ends.
	@Schema(name = "ChatReasoningEvent")
	record Reasoning(@Schema(requiredMode = REQUIRED) String text) implements ChatEvent {

		@Override
		@JsonProperty
		@Schema(requiredMode = REQUIRED, allowableValues = REASONING)
		public String type() {
			return REASONING;
		}

	}

	/// The model began to write a call of `tool` and has not finished its arguments. `toolCall` is the position the
	/// call's `tool` event will have among the turn's `tool` events; a call the model never finishes has none.
	@Schema(name = "ChatToolCallStartedEvent")
	record ToolCallStarted(@Schema(requiredMode = REQUIRED, example = "searchTickets") String tool,
			@Schema(requiredMode = REQUIRED, description = "Counts from 0") int toolCall) implements ChatEvent {

		@Override
		@JsonProperty
		@Schema(requiredMode = REQUIRED, allowableValues = TOOL_STARTED)
		public String type() {
			return TOOL_STARTED;
		}

	}

	/// The model calls `tool` with the arguments it chose. The signed-in user's id is never one of them, and the
	/// tool's result is never sent.
	@Schema(name = "ChatToolCallEvent")
	record ToolCall(@Schema(requiredMode = REQUIRED, example = "searchTickets") String tool,
			@Schema(requiredMode = REQUIRED, description = "The arguments as the model wrote them")
			Map<String, Object> arguments) implements ChatEvent {

		@Override
		@JsonProperty
		@Schema(requiredMode = REQUIRED, allowableValues = TOOL)
		public String type() {
			return TOOL;
		}

	}

	/// The tickets a tool call returned, as the user reads them in the ticket list and never as the model read them
	/// (chat ADR 0010). `toolCall` is the position of that call's `tool` event among the turn's `tool` events; a
	/// search also has the `query` that lists the same tickets.
	@Schema(name = "ChatTicketsEvent")
	record Tickets(@Schema(requiredMode = REQUIRED, description = "Counts from 0") int toolCall,
			@Schema(requiredMode = REQUIRED) List<TicketSummary> tickets,
			@Schema(requiredMode = REQUIRED, nullable = true) @Nullable TicketListQuery query) implements ChatEvent {

		@Override
		@JsonProperty
		@Schema(requiredMode = REQUIRED, allowableValues = TICKETS)
		public String type() {
			return TICKETS;
		}

	}

	/// The chunks a search of the knowledge base found for the user's audience, as the user reads them on the knowledge
	/// pages and never as the model read them (knowledge ADR 0005). `toolCall` is the position of that call's `tool`
	/// event, as in [Tickets]; the model cites the sources by number, and `firstNumber` is the number of the first.
	@Schema(name = "ChatSourcesEvent")
	record Sources(@Schema(requiredMode = REQUIRED, description = "Counts from 0") int toolCall,
			@Schema(requiredMode = REQUIRED, description = "The number the answer cites the first source by; the "
					+ "others follow in order. Counts from 1 through the turn's searches") int firstNumber,
			@Schema(requiredMode = REQUIRED, description = "Nearest first") List<KnowledgeResult> sources)
			implements ChatEvent {

		@Override
		@JsonProperty
		@Schema(requiredMode = REQUIRED, allowableValues = SOURCES)
		public String type() {
			return SOURCES;
		}

	}

	/// The next piece of the answer text, Markdown written by the model.
	@Schema(name = "ChatTokenEvent")
	record Token(@Schema(requiredMode = REQUIRED) String text) implements ChatEvent {

		@Override
		@JsonProperty
		@Schema(requiredMode = REQUIRED, allowableValues = TOKEN)
		public String type() {
			return TOKEN;
		}

	}

	/// The answer is complete; the conversation remembers this turn.
	@Schema(name = "ChatDoneEvent")
	record Done() implements ChatEvent {

		@Override
		@JsonProperty
		@Schema(requiredMode = REQUIRED, allowableValues = DONE)
		public String type() {
			return DONE;
		}

	}

	/// The answer failed after the stream started; the conversation remembers nothing of this turn.
	@Schema(name = "ChatErrorEvent")
	record Error(@Schema(requiredMode = REQUIRED) ChatErrorCode code) implements ChatEvent {

		@Override
		@JsonProperty
		@Schema(requiredMode = REQUIRED, allowableValues = ERROR)
		public String type() {
			return ERROR;
		}

	}

	/// A tool has changed the ticket `reference`, so the SPA refreshes what it shows of it (chat ADR 0011).
	@Schema(name = "ChatTicketChangedEvent")
	record TicketChanged(@Schema(requiredMode = REQUIRED, example = "RET-1042") String reference)
			implements ChatEvent {

		@Override
		@JsonProperty
		@Schema(requiredMode = REQUIRED, allowableValues = TICKET_CHANGED)
		public String type() {
			return TICKET_CHANGED;
		}

	}

	/// A tool has proposed `action`, which nothing has performed: the user confirms or rejects it on a card, by
	/// `proposalId` (chat ADR 0012). The cards of the proposed actions it `supersedes` say they were replaced.
	@Schema(name = "ChatConfirmationEvent")
	record Confirmation(@Schema(requiredMode = REQUIRED) UUID proposalId,
			@Schema(requiredMode = REQUIRED) ProposedAction action,
			@Schema(requiredMode = REQUIRED, description = "When the proposed action expires undecided")
			Instant expiresAt,
			@Schema(requiredMode = REQUIRED, description = "The proposed actions of earlier turns this one replaces")
			List<UUID> supersedes) implements ChatEvent {

		@Override
		@JsonProperty
		@Schema(requiredMode = REQUIRED, allowableValues = CONFIRMATION)
		public String type() {
			return CONFIRMATION;
		}

	}

}
