package app.retrofit.ticket;

import static app.retrofit.ticket.TicketStatus.CLOSED;
import static app.retrofit.ticket.TicketStatus.IN_PROGRESS;
import static app.retrofit.ticket.TicketStatus.NEW;
import static app.retrofit.ticket.TicketStatus.RESOLVED;
import static app.retrofit.ticket.TicketStatus.WAITING_FOR_CUSTOMER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import app.retrofit.organization.Caller;
import app.retrofit.ticket.TicketRefusal.NotForCaller;
import app.retrofit.ticket.TicketRefusal.NotInState;
import app.retrofit.ticket.TicketRefusal.Reason;

/// Who may do what to a ticket in which status, as ADR 0004 lists it.
class TicketPolicyTests {

	private static final UUID AUTHOR_ID = UUID.randomUUID();

	private static final UUID ORGANIZATION_ID = UUID.randomUUID();

	private static final Caller AUTHOR = new Caller.Customer(AUTHOR_ID, ORGANIZATION_ID);

	/// A customer of the author's organization who did not raise the ticket.
	private static final Caller COLLEAGUE = new Caller.Customer(UUID.randomUUID(), ORGANIZATION_ID);

	private static final Caller SUPPORT = new Caller.Support(UUID.randomUUID());

	@Test
	void supportMovesFollowTheLifecycle() {
		var allowed = Map.of(
				NEW, Set.of(IN_PROGRESS, WAITING_FOR_CUSTOMER, RESOLVED),
				IN_PROGRESS, Set.of(WAITING_FOR_CUSTOMER, RESOLVED),
				WAITING_FOR_CUSTOMER, Set.of(IN_PROGRESS, RESOLVED),
				RESOLVED, Set.of(IN_PROGRESS),
				CLOSED, Set.<TicketStatus>of());

		for (var from : TicketStatus.values()) {
			assertThat(new TicketPolicy(SUPPORT, AUTHOR_ID, from).nextStatuses()).as("from %s", from)
					.isEqualTo(allowed.get(from));
		}
	}

	@Test
	void customersChangeNoStatus() {
		for (var from : TicketStatus.values()) {
			assertThat(new TicketPolicy(AUTHOR, AUTHOR_ID, from).nextStatuses()).as("from %s", from).isEmpty();
		}
	}

	/// One row per caller, one column per status in the order NEW, IN_PROGRESS, WAITING_FOR_CUSTOMER, RESOLVED, CLOSED:
	/// `A` allowed, `F` not for this caller, `C` refused because the ticket is closed, `R` because it is not resolved,
	/// `N` because it is no longer new.
	@Test
	void decisionsFollowTheLifecycle() {
		var expected = Map.of(
				TicketAction.EDIT_CONTENT, rows("ANNNC", "FFFFF", "AAAAC"),
				TicketAction.CHANGE_STATUS, rows("FFFFF", "FFFFF", "AAAAC"),
				TicketAction.CLASSIFY, rows("FFFFF", "FFFFF", "AAAAC"),
				TicketAction.ASSIGN, rows("FFFFF", "FFFFF", "AAAAC"),
				TicketAction.COMMENT, rows("AAAAC", "AAAAC", "AAAAA"),
				TicketAction.ADD_INTERNAL_NOTE, rows("FFFFF", "FFFFF", "AAAAA"),
				TicketAction.CLOSE, rows("AAAAC", "FFFFF", "RRRAC"),
				TicketAction.LINK, rows("FFFFF", "FFFFF", "AAAAA"));
		assertThat(expected.keySet()).containsExactlyInAnyOrder(TicketAction.values());

		var callers = List.of(AUTHOR, COLLEAGUE, SUPPORT);
		var names = List.of("author", "colleague", "support");
		for (var action : TicketAction.values()) {
			for (var row = 0; row < callers.size(); row++) {
				for (var status : TicketStatus.values()) {
					var decision = new TicketPolicy(callers.get(row), AUTHOR_ID, status).decide(action);
					assertThat(decision).as("%s by %s on %s", action, names.get(row), status)
							.isEqualTo(decision(expected.get(action)[row].charAt(status.ordinal()), action));
				}
			}
		}
	}

	@Test
	void allowedActionsAreTheAllowedDecisions() {
		assertThat(new TicketPolicy(SUPPORT, AUTHOR_ID, RESOLVED).allowedActions()).containsExactlyInAnyOrder(
				TicketAction.EDIT_CONTENT, TicketAction.CHANGE_STATUS, TicketAction.CLASSIFY, TicketAction.ASSIGN,
				TicketAction.COMMENT, TicketAction.ADD_INTERNAL_NOTE, TicketAction.CLOSE, TicketAction.LINK);
		assertThat(new TicketPolicy(SUPPORT, AUTHOR_ID, CLOSED).allowedActions())
				.containsExactlyInAnyOrder(TicketAction.COMMENT, TicketAction.ADD_INTERNAL_NOTE, TicketAction.LINK);
		assertThat(new TicketPolicy(AUTHOR, AUTHOR_ID, NEW).allowedActions())
				.containsExactlyInAnyOrder(TicketAction.EDIT_CONTENT, TicketAction.COMMENT, TicketAction.CLOSE);
		assertThat(new TicketPolicy(AUTHOR, AUTHOR_ID, IN_PROGRESS).allowedActions())
				.containsExactlyInAnyOrder(TicketAction.COMMENT, TicketAction.CLOSE);
		assertThat(new TicketPolicy(COLLEAGUE, AUTHOR_ID, NEW).allowedActions())
				.containsExactly(TicketAction.COMMENT);
		assertThat(new TicketPolicy(AUTHOR, AUTHOR_ID, CLOSED).allowedActions()).isEmpty();
	}

	@Test
	void fieldsAreEditableOnlyWhenEveryEditActionIsAllowed() {
		for (var status : TicketStatus.values()) {
			for (var caller : List.of(AUTHOR, COLLEAGUE, SUPPORT)) {
				var policy = new TicketPolicy(caller, AUTHOR_ID, status);
				assertThat(policy.fieldsEditable()).as("%s in %s", caller, status)
						.isEqualTo(policy.allowedActions().containsAll(TicketPolicy.EDIT_ACTIONS));
			}
		}
		assertThat(new TicketPolicy(SUPPORT, AUTHOR_ID, RESOLVED).fieldsEditable()).isTrue();
		assertThat(new TicketPolicy(SUPPORT, AUTHOR_ID, CLOSED).fieldsEditable()).isFalse();
		assertThat(new TicketPolicy(AUTHOR, AUTHOR_ID, NEW).fieldsEditable()).isFalse();
	}

	@Test
	void refusalsAreTheRefusedDecisions() {
		assertThat(new TicketPolicy(SUPPORT, AUTHOR_ID, NEW).refusals())
				.containsOnly(entry(TicketAction.CLOSE, new NotInState(TicketAction.CLOSE, Reason.NOT_RESOLVED)));
		assertThat(new TicketPolicy(AUTHOR, AUTHOR_ID, IN_PROGRESS).refusals()).containsOnly(
				entry(TicketAction.EDIT_CONTENT, new NotInState(TicketAction.EDIT_CONTENT, Reason.NOT_NEW)),
				entry(TicketAction.CHANGE_STATUS, new NotForCaller(TicketAction.CHANGE_STATUS)),
				entry(TicketAction.CLASSIFY, new NotForCaller(TicketAction.CLASSIFY)),
				entry(TicketAction.ASSIGN, new NotForCaller(TicketAction.ASSIGN)),
				entry(TicketAction.ADD_INTERNAL_NOTE, new NotForCaller(TicketAction.ADD_INTERNAL_NOTE)),
				entry(TicketAction.LINK, new NotForCaller(TicketAction.LINK)));
	}

	private static TicketPolicy.Decision decision(char code, TicketAction action) {
		return switch (code) {
			case 'A' -> new TicketPolicy.Allowed();
			case 'F' -> new NotForCaller(action);
			case 'C' -> new NotInState(action, Reason.CLOSED);
			case 'R' -> new NotInState(action, Reason.NOT_RESOLVED);
			case 'N' -> new NotInState(action, Reason.NOT_NEW);
			default -> throw new IllegalArgumentException("No decision is spelled " + code);
		};
	}

	private static String[] rows(String author, String colleague, String support) {
		return new String[] { author, colleague, support };
	}

}
