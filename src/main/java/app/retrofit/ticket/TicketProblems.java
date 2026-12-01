package app.retrofit.ticket;

import java.util.List;

import org.springframework.http.HttpStatus;

import app.retrofit.platform.FieldError;
import app.retrofit.platform.ProblemException;
import app.retrofit.ticket.TicketRefusal.Invalid;
import app.retrofit.ticket.TicketRefusal.Modified;
import app.retrofit.ticket.TicketRefusal.NotFound;
import app.retrofit.ticket.TicketRefusal.NotForCaller;
import app.retrofit.ticket.TicketRefusal.NotInState;

final class TicketProblems {

	private static final String FORBIDDEN_SLUG = "ticket/forbidden";

	private static final String FORBIDDEN_TITLE = "Operation not allowed";

	private static final String FORBIDDEN_DETAIL = "Your role does not allow this operation.";

	private TicketProblems() {
	}

	/// The one place a [TicketRefusal] becomes the problem the REST API answers. `reference` names the ticket the
	/// command addresses, which a [NotInState]'s detail spells; a [NotFound] names its own.
	static TicketRefusedException refused(TicketRefusal refusal, String reference) {
		return switch (refusal) {
			// The one body for a missing ticket and for one the caller may not see, so neither reveals which it was.
			case NotFound(var missing) -> new TicketRefusedException(refusal, HttpStatus.NOT_FOUND, "ticket/not-found",
					"Ticket not found", "There is no ticket " + missing + " you can see.", List.of());
			// The caller may see the ticket but this operation is not open to their role.
			case NotForCaller _ -> new TicketRefusedException(refusal, HttpStatus.FORBIDDEN, FORBIDDEN_SLUG,
					FORBIDDEN_TITLE, FORBIDDEN_DETAIL, List.of());
			case NotInState(var action, var reason) -> notInState(refusal, reference, action, reason);
			// The `If-Match` does not name the ticket's current version, which is sent back as the `ETag`.
			case Modified(var currentVersion) -> {
				var problem = new TicketRefusedException(refusal, HttpStatus.PRECONDITION_FAILED, "ticket/modified",
						"Ticket modified", "The ticket changed after you read it. Reload it and try again.", List.of());
				problem.getHeaders().setETag(EntityTags.format(currentVersion));
				yield problem;
			}
			case Invalid invalid -> invalid(invalid);
		};
	}

	static TicketRefusedException notFound(String reference) {
		return refused(new NotFound(reference), reference);
	}

	/// The fields' refusal, unless `errors` is empty; also for raising a ticket, which has no reference yet.
	static void throwIfInvalid(List<FieldError> errors) {
		if (!errors.isEmpty()) {
			throw invalid(new Invalid(List.copyOf(errors)));
		}
	}

	/// Support staff raising a ticket, which is not a [TicketAction] the policy decides.
	static ProblemException forbidden() {
		return ProblemException.forbidden(FORBIDDEN_SLUG, FORBIDDEN_TITLE, FORBIDDEN_DETAIL);
	}

	/// A conditional write sent without `If-Match`.
	static ProblemException preconditionRequired() {
		return ProblemException.preconditionRequired("ticket/precondition-required", "If-Match required",
				"Send the ticket's current ETag in If-Match.");
	}

	/// The `Idempotency-Key` already stands for another request of this user: another payload, operation or ticket.
	static ProblemException keyReused() {
		return ProblemException.unprocessable("idempotency/key-reused", "Idempotency key reused",
				"This Idempotency-Key was already used for a different request.");
	}

	private static TicketRefusedException notInState(TicketRefusal refusal, String reference, TicketAction action,
			TicketRefusal.Reason reason) {
		return switch (reason) {
			case CLOSED -> action == TicketAction.CLOSE
					? conflict(refusal, "ticket/already-closed", "Ticket already closed",
							"Ticket " + reference + " is already closed.")
					// A customer writing to a closed ticket; support may still comment on it.
					: conflict(refusal, "ticket/closed", "Ticket closed",
							"Ticket " + reference + " is closed. To follow up, create a new ticket.");
			// Support staff closing a ticket that is not resolved: every closed ticket says why it ended.
			case NOT_RESOLVED -> conflict(refusal, "ticket/not-resolved", "Ticket not resolved",
					"Resolve ticket " + reference + " before closing it.");
			// The author editing a ticket that is past NEW: support staff are working from its text, so a correction
			// is a comment.
			case NOT_NEW -> conflict(refusal, "ticket/not-editable", "Ticket not editable",
					"Support is already working on ticket " + reference + ". Add a comment instead.");
		};
	}

	private static TicketRefusedException invalid(Invalid refusal) {
		return new TicketRefusedException(refusal, HttpStatus.UNPROCESSABLE_CONTENT, "validation", "Validation failed",
				"One or more request fields are invalid.", refusal.errors());
	}

	private static TicketRefusedException conflict(TicketRefusal refusal, String typeSlug, String title,
			String detail) {
		return new TicketRefusedException(refusal, HttpStatus.CONFLICT, typeSlug, title, detail, List.of());
	}

}
