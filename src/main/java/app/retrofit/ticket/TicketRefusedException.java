package app.retrofit.ticket;

import java.util.List;

import org.springframework.http.HttpStatus;

import app.retrofit.platform.ProblemException;

/// A [TicketCommands] refusal: the problem the REST API answers, with the [TicketRefusal] an in-process caller reads.
/// It stays an exception rather than a returned result, so a comment refused after its `Idempotency-Key` claim rolls
/// the claim back with the transaction (ADR 0003).
///
/// Public because the chat's tools catch it from outside this package (chat ADR 0011).
public final class TicketRefusedException extends ProblemException {

	private final transient TicketRefusal refusal;

	TicketRefusedException(TicketRefusal refusal, HttpStatus status, String typeSlug, String title, String detail,
			List<?> errors) {
		super(status, typeSlug, title, detail, errors);
		this.refusal = refusal;
	}

	public TicketRefusal refusal() {
		return refusal;
	}

}
