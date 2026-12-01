package app.retrofit.ticket;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonIgnore;

import io.swagger.v3.oas.annotations.media.Schema;

/// `comments` and `history` are in chronological order. `refusals` holds why each action outside `allowedActions` is
/// refused, for the in-process callers that explain it; it stays out of the contract.
///
/// Public because the chat reads tickets through [TicketQueries] from outside this package.
public record TicketDetails(@Schema(requiredMode = REQUIRED) TicketSummary summary,
		@Schema(requiredMode = REQUIRED, description = "Rises with every change; sent as the `ETag`") long version,
		@Schema(requiredMode = REQUIRED) String description,
		@Schema(requiredMode = REQUIRED, nullable = true) @Nullable String resolution,
		@Schema(requiredMode = REQUIRED) List<TicketComment> comments,
		@Schema(requiredMode = REQUIRED) List<TicketAuditEntry> history,
		@Schema(requiredMode = REQUIRED) List<TicketLink> links,
		@Schema(requiredMode = REQUIRED, description = "What the caller may do to the ticket in its current status")
		Set<TicketAction> allowedActions,
		@Schema(requiredMode = REQUIRED,
				description = "The statuses the caller may change the ticket to; closing is its own action")
		Set<TicketStatus> nextStatuses,
		@Schema(requiredMode = REQUIRED, description = "Whether the caller may edit the ticket's fields, which needs "
				+ "CHANGE_STATUS, CLASSIFY and ASSIGN at once")
		boolean fieldsEditable,
		@JsonIgnore Map<TicketAction, TicketRefusal> refusals) {

	/// Why the caller may not take `action` now, or empty when it is one of the [#allowedActions].
	public Optional<TicketRefusal> refusal(TicketAction action) {
		return Optional.ofNullable(refusals.get(action));
	}

}
