package app.retrofit.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import app.retrofit.RandomPortContext;
import app.retrofit.platform.FieldError;
import app.retrofit.platform.ProblemException;
import app.retrofit.ticket.TicketChanges.Field;

/// The assignment command the chat's `assignTicket` calls in-process: it asks the policy about [TicketAction#ASSIGN]
/// alone, whatever it decides about the ticket's other fields (chat ADR 0011).
@Transactional
class AssignTicketTests extends RandomPortContext {

	@Autowired
	TicketCommands commands;

	TicketFixtures fixtures;

	@BeforeEach
	void setUp() {
		fixtures = new TicketFixtures(jdbc);
	}

	@Test
	void customerIsRefusedTheAssignment() {
		var customer = fixtures.customer(fixtures.organization());
		var ticket = fixtures.ticket(customer).insert();

		var refused = catchThrowableOfType(TicketRefusedException.class,
				() -> commands.assign(customer, ticket.reference(), keep(), new Field.Cleared<>(), "\"0\""));

		assertThat(refused.refusal()).isEqualTo(new TicketRefusal.NotForCaller(TicketAction.ASSIGN));
	}

	@Test
	void aClosedTicketIsRefusedTheAssignment() {
		var team = fixtures.team();
		var support = fixtures.support(team);
		var ticket = fixtures.ticket(fixtures.customer(fixtures.organization())).team(team)
				.closedAfter(Duration.ofHours(1)).insert();

		var refused = catchThrowableOfType(TicketRefusedException.class,
				() -> commands.assign(support, ticket.reference(), keep(), new Field.Present<>(support), "\"0\""));

		assertThat(refused.refusal())
				.isEqualTo(new TicketRefusal.NotInState(TicketAction.ASSIGN, TicketRefusal.Reason.CLOSED));
	}

	/// A retry after a lost response is no conflict (ADR 0003): it changes nothing, so neither the missing `If-Match`
	/// nor the closed status refuses it.
	@Test
	void anAssignmentTheClosedTicketAlreadyHoldsAnswersItWithoutIfMatch() {
		var team = fixtures.team();
		var support = fixtures.support(team);
		var ticket = fixtures.ticket(fixtures.customer(fixtures.organization())).team(team).assignee(support)
				.closedAfter(Duration.ofHours(1)).insert();

		var answered = commands.assign(support, ticket.reference(), keep(), new Field.Present<>(support), null);

		assertThat(answered.version()).isZero();
	}

	@Test
	void aChangeNeedsTheCurrentIfMatchBeforeTheStatusIsLookedAt() {
		var team = fixtures.team();
		var support = fixtures.support(team);
		var ticket = fixtures.ticket(fixtures.customer(fixtures.organization())).team(team)
				.closedAfter(Duration.ofHours(1)).version(3).insert();

		var missing = catchThrowableOfType(ProblemException.class,
				() -> commands.assign(support, ticket.reference(), keep(), new Field.Present<>(support), null));
		var stale = catchThrowableOfType(TicketRefusedException.class,
				() -> commands.assign(support, ticket.reference(), keep(), new Field.Present<>(support), "\"2\""));

		assertThat(missing.typeSlug()).isEqualTo("ticket/precondition-required");
		assertThat(stale.refusal()).isEqualTo(new TicketRefusal.Modified(3));
	}

	@Test
	void anotherTeamTakesTheTicketWithoutItsAssignee() {
		var team = fixtures.team();
		var assignee = fixtures.support(team);
		var otherTeam = fixtures.team();
		var ticket = fixtures.ticket(fixtures.customer(fixtures.organization())).team(team).assignee(assignee)
				.insert();

		var assigned = commands.assign(fixtures.support(otherTeam), ticket.reference(), new Field.Present<>(otherTeam),
				new Field.Absent<>(), "\"0\"");

		assertThat(assigned.summary().team()).extracting(NamedRef::id).isEqualTo(otherTeam);
		assertThat(assigned.summary().assignee()).isNull();
		assertThat(assigned.version()).isEqualTo(1);
	}

	@Test
	void reassigningToANamesakeOfTheAssigneeIsAuditedWithOneNameTwice() {
		var team = fixtures.team();
		var assignee = fixtures.support(team);
		var namesake = fixtures.namesake(assignee, team);
		var ticket = fixtures.ticket(fixtures.customer(fixtures.organization())).team(team).assignee(assignee)
				.insert();

		var assigned = commands.assign(assignee, ticket.reference(), keep(), new Field.Present<>(namesake), "\"0\"");

		assertThat(assigned.summary().assignee()).extracting(NamedRef::id).isEqualTo(namesake);
		var name = fixtures.displayName(assignee);
		assertThat(jdbc.sql("SELECT field, old_value, new_value FROM ticket_audit_entry WHERE ticket_id = :id")
				.param("id", ticket.id()).query().listOfRows())
				.containsExactly(Map.of("field", "ASSIGNEE", "old_value", name, "new_value", name));
	}

	@Test
	void anAssigneeOutsideTheTicketsTeamIsInvalid() {
		var team = fixtures.team();
		var support = fixtures.support(team);
		var outsider = fixtures.support(fixtures.team());
		var ticket = fixtures.ticket(fixtures.customer(fixtures.organization())).team(team).insert();

		var refused = catchThrowableOfType(TicketRefusedException.class,
				() -> commands.assign(support, ticket.reference(), keep(), new Field.Present<>(outsider), "\"0\""));

		assertThat(refused.refusal()).isInstanceOfSatisfying(TicketRefusal.Invalid.class,
				invalid -> assertThat(invalid.errors()).extracting(FieldError::code)
						.containsExactly("assigneeId.not-in-team"));
	}

	/// The ticket's team, kept.
	private static Field<UUID> keep() {
		return new Field.Absent<>();
	}

}
