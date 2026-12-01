package app.retrofit.chat;

/// What a tool that proposes a write returns to the model: whether the user now decides on a card, or why nothing was
/// proposed (chat ADR 0012). Either way nothing has been written; `message` says so, for the model to tell the user.
sealed interface TicketProposal {

	record Proposed(String message) implements TicketProposal {
	}

	record NotProposed(String message) implements TicketProposal {
	}

}
