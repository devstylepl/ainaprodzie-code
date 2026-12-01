package app.retrofit.chat;

import java.util.List;
import java.util.UUID;

/// What `assignTicket` returns to the model: the ticket as the assignment left it, or why nothing was assigned.
sealed interface TicketAssignment {

	record Assigned(TicketLine ticket) implements TicketAssignment {
	}

	/// Nothing was written; `message` says why, for the model to tell the user or to ask them.
	record NotAssigned(String message) implements TicketAssignment {
	}

	/// Nothing was written, because the assignee's name matches several support staff the user may see. Each
	/// candidate names its person in an `assignee` field with the id beside it, so the model reads each as a
	/// placeholder of their own and can pass the one the user picks (chat ADR 0009).
	record Ambiguous(String message, List<Candidate> candidates) implements TicketAssignment {
	}

	record Candidate(String assignee, UUID assigneeId, String team) {
	}

}
