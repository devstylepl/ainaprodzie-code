package app.retrofit.ticket;

import java.time.Instant;
import java.util.UUID;

/// A resolved or closed ticket with its resolution, as the knowledge base imports it: no comments, no internal notes
/// (knowledge ADR 0003).
///
/// Public because the knowledge base reads it through [TicketQueries#resolvedTickets()] from outside this package.
public record ResolvedTicket(String reference, UUID organizationId, String title, String description,
		String resolution, Instant updatedAt) {
}
