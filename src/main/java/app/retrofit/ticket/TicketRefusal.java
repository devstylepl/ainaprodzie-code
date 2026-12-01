package app.retrofit.ticket;

import java.util.List;

import app.retrofit.platform.FieldError;

/// Why a caller may not take an action on a ticket now. [TicketPolicy] decides [NotForCaller] and [NotInState], which
/// the read side reports per action as [TicketDetails#refusal]; [TicketCommands] refuses with every kind as a
/// [TicketRefusedException], and only `TicketProblems` turns one into the problem the REST API answers.
///
/// Public because the chat's tools read the reason from outside this package (chat ADR 0011).
public sealed interface TicketRefusal {

	/// There is no such ticket, or the caller may not see it; the two read the same.
	record NotFound(String reference) implements TicketRefusal {
	}

	/// The caller's role, or their relation to the ticket, never allows `action`.
	record NotForCaller(TicketAction action) implements TicketRefusal, TicketPolicy.Decision {
	}

	/// The caller could take `action`, but not while the ticket is in its current status.
	record NotInState(TicketAction action, Reason reason) implements TicketRefusal, TicketPolicy.Decision {
	}

	/// The ticket changed since the version the caller read; `currentVersion` is the one to read again.
	record Modified(long currentVersion) implements TicketRefusal {
	}

	/// What the caller sent breaks the rules of its fields.
	record Invalid(List<FieldError> errors) implements TicketRefusal {
	}

	enum Reason {

		CLOSED, NOT_RESOLVED,

		/// The author edits the title and description only while nobody has started working from them.
		NOT_NEW

	}

}
