package app.retrofit.chat;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import app.retrofit.ticket.NamedRef;
import app.retrofit.ticket.TicketCategory;
import app.retrofit.ticket.TicketPriority;
import app.retrofit.ticket.TicketStatus;
import app.retrofit.ticket.TicketSummary;

/// One ticket as a tool returns it: names instead of ids, and the waiting time both as text and in minutes. The ids of
/// its people are there for [PseudonymizingToolCallback], which tells two people with one name apart by them and
/// removes them, so no UUID reaches the model (chat ADR 0009).
record TicketLine(String reference, String title, String organization, String author, UUID authorId,
		@Nullable TicketCategory category, TicketPriority priority, TicketStatus status, @Nullable String team,
		@Nullable String assignee, @Nullable UUID assigneeId, Instant createdAt, Instant updatedAt,
		@Nullable Instant firstResponseAt, @Nullable Instant closedAt, String waitingTime, long waitingMinutes,
		Instant responseDeadline, boolean slaBreached) {

	static TicketLine of(TicketSummary ticket) {
		var waiting = ticket.sla().waitingTime();
		return new TicketLine(ticket.reference(), ticket.title(), ticket.organization().name(), ticket.author().name(),
				ticket.author().id(), ticket.category(), ticket.priority(), ticket.status(), name(ticket.team()),
				name(ticket.assignee()), id(ticket.assignee()), ticket.createdAt(), ticket.updatedAt(),
				ticket.firstResponseAt(), ticket.closedAt(), text(waiting), waiting.toMinutes(),
				ticket.sla().responseDeadline(), ticket.sla().breached());
	}

	/// `3 d 4 h`, `2 h 5 min` or `45 min`: the two largest units are enough to compare and to say.
	static String text(Duration duration) {
		if (duration.toDays() > 0) {
			return duration.toDays() + " d " + duration.toHoursPart() + " h";
		}
		if (duration.toHours() > 0) {
			return duration.toHours() + " h " + duration.toMinutesPart() + " min";
		}
		return duration.toMinutes() + " min";
	}

	private static @Nullable String name(@Nullable NamedRef ref) {
		return ref == null ? null : ref.name();
	}

	private static @Nullable UUID id(@Nullable NamedRef ref) {
		return ref == null ? null : ref.id();
	}

}
