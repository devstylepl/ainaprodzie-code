package app.retrofit.chat;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonProperty;

import app.retrofit.ticket.TicketCategory;
import app.retrofit.ticket.TicketStatus;
import io.swagger.v3.oas.annotations.media.DiscriminatorMapping;
import io.swagger.v3.oas.annotations.media.Schema;

/// A write the chat has prepared at the user's request, which runs only once the user confirms it (chat ADR 0012).
/// The SPA renders the card from these typed fields, in the interface language, so the user confirms what the server
/// will run, never the model's description of it. The values are the user's, with the placeholders restored; a close
/// and a comment also carry the ticket's `title` and `status`, and a comment its `organization`, as the tool read them
/// through `TicketQueries` as the user, so the card names the ticket and a public comment's readers. They are the
/// ticket as it was proposed, never the model's text, and the write does not depend on them.
@Schema(name = "ProposedAction", discriminatorProperty = "operation",
		oneOf = { ProposedAction.Raise.class, ProposedAction.Close.class, ProposedAction.Comment.class },
		discriminatorMapping = {
				@DiscriminatorMapping(value = ProposedAction.RAISE, schema = ProposedAction.Raise.class),
				@DiscriminatorMapping(value = ProposedAction.CLOSE, schema = ProposedAction.Close.class),
				@DiscriminatorMapping(value = ProposedAction.COMMENT, schema = ProposedAction.Comment.class) })
sealed interface ProposedAction {

	String RAISE = "raise";

	String CLOSE = "close";

	String COMMENT = "comment";

	/// The discriminator.
	String operation();

	/// A new ticket is raised in the customer's organization, untriaged unless the user named its `category`.
	@Schema(name = "ProposedRaise")
	record Raise(@Schema(requiredMode = REQUIRED, example = "Export to PDF fails") String title,
			@Schema(requiredMode = REQUIRED) String description,
			@Schema(requiredMode = REQUIRED, nullable = true) @Nullable TicketCategory category)
			implements ProposedAction {

		@Override
		@JsonProperty
		@Schema(requiredMode = REQUIRED, allowableValues = RAISE)
		public String operation() {
			return RAISE;
		}

	}

	/// The ticket `reference` is closed, with `resolution` when the user gave one.
	@Schema(name = "ProposedClose")
	record Close(@Schema(requiredMode = REQUIRED, example = "RET-1042") String reference,
			@Schema(requiredMode = REQUIRED, example = "Export to PDF fails") String title,
			@Schema(requiredMode = REQUIRED) TicketStatus status,
			@Schema(requiredMode = REQUIRED, nullable = true) @Nullable String resolution) implements ProposedAction {

		@Override
		@JsonProperty
		@Schema(requiredMode = REQUIRED, allowableValues = CLOSE)
		public String operation() {
			return CLOSE;
		}

	}

	/// `body` is added to the ticket `reference`: an internal note, read only by support staff, when `internal`, and a
	/// public comment, which support staff and the ticket's `organization` read, otherwise.
	@Schema(name = "ProposedComment")
	record Comment(@Schema(requiredMode = REQUIRED, example = "RET-1042") String reference,
			@Schema(requiredMode = REQUIRED, example = "Export to PDF fails") String title,
			@Schema(requiredMode = REQUIRED) TicketStatus status,
			@Schema(requiredMode = REQUIRED, example = "Acme Corp") String organization,
			@Schema(requiredMode = REQUIRED) String body, @Schema(requiredMode = REQUIRED) boolean internal)
			implements ProposedAction {

		@Override
		@JsonProperty
		@Schema(requiredMode = REQUIRED, allowableValues = COMMENT)
		public String operation() {
			return COMMENT;
		}

	}

}
