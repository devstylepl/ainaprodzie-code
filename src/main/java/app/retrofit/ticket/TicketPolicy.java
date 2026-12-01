package app.retrofit.ticket;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import app.retrofit.organization.Caller;
import app.retrofit.ticket.TicketRefusal.NotForCaller;
import app.retrofit.ticket.TicketRefusal.NotInState;
import app.retrofit.ticket.TicketRefusal.Reason;

/// What `caller` may do to a ticket by `authorId` while it is in `status` (ADR 0004). The commands refuse through
/// [#decide] and the read side reports [#allowedActions], [#refusals], [#nextStatuses] and [#fieldsEditable], so the
/// rules live here once.
///
/// It decides on the caller and the ticket's state only; rules about what a write sends, such as a resolution for
/// RESOLVED or an assignee from the ticket's team, stay with the command.
record TicketPolicy(Caller caller, UUID authorId, TicketStatus status) {

	/// One edit of the ticket's fields may carry any of these actions' fields, so it needs all of them.
	static final List<TicketAction> EDIT_ACTIONS =
			List.of(TicketAction.CHANGE_STATUS, TicketAction.CLASSIFY, TicketAction.ASSIGN);

	/// A [NotForCaller] holds whatever state the ticket is in, so a command refuses it before anything else; a
	/// [NotInState] depends on the ticket's current status, so a command refuses it only after `If-Match` (an edit, a
	/// close) or the `Idempotency-Key` replay (a comment), see ADR 0003. Both are the [TicketRefusal] they decide.
	sealed interface Decision permits Allowed, NotForCaller, NotInState {
	}

	record Allowed() implements Decision {
	}

	Decision decide(TicketAction action) {
		var support = caller instanceof Caller.Support;
		var closed = status == TicketStatus.CLOSED;
		return switch (action) {
			case EDIT_CONTENT -> switch (caller) {
				case Caller.Customer customer when !customer.id().equals(authorId) -> new NotForCaller(action);
				case Caller.Customer _ when !closed && status != TicketStatus.NEW ->
					new NotInState(action, Reason.NOT_NEW);
				case Caller.Customer _, Caller.Support _ -> open(action);
			};
			case CHANGE_STATUS, CLASSIFY, ASSIGN -> !support ? new NotForCaller(action) : open(action);
			case COMMENT -> support ? new Allowed() : open(action);
			case ADD_INTERNAL_NOTE, LINK -> support ? new Allowed() : new NotForCaller(action);
			case CLOSE -> switch (caller) {
				case Caller.Customer customer when !customer.id().equals(authorId) -> new NotForCaller(action);
				case Caller.Customer _ -> open(action);
				case Caller.Support _ when !closed && status != TicketStatus.RESOLVED ->
					new NotInState(action, Reason.NOT_RESOLVED);
				case Caller.Support _ -> open(action);
			};
		};
	}

	Set<TicketAction> allowedActions() {
		return Arrays.stream(TicketAction.values())
				.filter(action -> decide(action) instanceof Allowed)
				.collect(Collectors.toCollection(() -> EnumSet.noneOf(TicketAction.class)));
	}

	/// Why the caller may not take each action that is not allowed, as [TicketDetails#refusal] reports it.
	Map<TicketAction, TicketRefusal> refusals() {
		var refusals = new EnumMap<TicketAction, TicketRefusal>(TicketAction.class);
		for (var action : TicketAction.values()) {
			if (decide(action) instanceof TicketRefusal refusal) {
				refusals.put(action, refusal);
			}
		}
		return refusals;
	}

	/// Whether every one of the [#EDIT_ACTIONS] is allowed, so the caller may edit the ticket's fields.
	boolean fieldsEditable() {
		return EDIT_ACTIONS.stream().allMatch(action -> decide(action) instanceof Allowed);
	}

	/// The statuses the caller may set from this one, none unless [#decide] lets them change the status: nothing
	/// returns to NEW, a resolved ticket only reopens, and CLOSED is reached only through close. In declaration order,
	/// as the facts editor lists them.
	Set<TicketStatus> nextStatuses() {
		if (!(decide(TicketAction.CHANGE_STATUS) instanceof Allowed)) {
			return EnumSet.noneOf(TicketStatus.class);
		}
		return Arrays.stream(TicketStatus.values())
				.filter(this::canMoveTo)
				.collect(Collectors.toCollection(() -> EnumSet.noneOf(TicketStatus.class)));
	}

	private Decision open(TicketAction action) {
		return status == TicketStatus.CLOSED ? new NotInState(action, Reason.CLOSED) : new Allowed();
	}

	private boolean canMoveTo(TicketStatus target) {
		return switch (status) {
			case NEW, IN_PROGRESS, WAITING_FOR_CUSTOMER -> target != status && target != TicketStatus.NEW
					&& target != TicketStatus.CLOSED;
			case RESOLVED -> target == TicketStatus.IN_PROGRESS;
			case CLOSED -> false;
		};
	}

}
