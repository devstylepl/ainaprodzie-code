package app.retrofit.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import app.retrofit.chat.AssigneeNames.Assign;
import app.retrofit.chat.AssigneeNames.Refused;
import app.retrofit.organization.Team;
import app.retrofit.organization.TeamMember;
import app.retrofit.ticket.NamedRef;
import app.retrofit.ticket.TicketChanges.Field;

/// How `assignTicket` reads the team and the assignee the model names (chat ADR 0011), over teams built by hand.
class AssigneeNamesTests {

	private final TeamMember me = member("Jan Kos");

	private final TeamMember annaKowalska = member("Anna Kowalska");

	private final TeamMember zofia = member("Zofia Wrona");

	private final TeamMember annaNowak = member("Anna Nowak");

	private final Team identity = team("Identity", me, annaKowalska);

	private final Team billing = team("Billing", zofia, annaNowak);

	private final NamedRef ofIdentity = new NamedRef(identity.id(), identity.name());

	private final AssigneeNames names = new AssigneeNames(me.id(), List.of(identity, billing));

	@Test
	void anAssigneeNamedWithoutATeamBringsTheirTeamToATicketThatHasNone() {
		var resolution = names.resolve("RET-1042", null, null, "Zofia Wrona", null);

		assertThat(resolution).isEqualTo(new Assign(billing, new Field.Present<>(zofia.id())));
	}

	/// A team name that matches none of several teams is as unclear as one that matches several of them.
	@Test
	void aTeamNameThatMatchesNoneAsksTheModelToAskTheUser() {
		var resolution = names.resolve("RET-1042", null, "Accounts", null, null);

		assertThat(resolution).isEqualTo(new Refused(new TicketAssignment.NotAssigned("No team named 'Accounts' "
				+ "among those you can see: Identity, Billing. Ask the user which one they mean.")));
	}

	/// The assignment runs without a confirmation, so it never moves a ticket to another team unasked.
	@Test
	void anAssigneeOfAnotherTeamThanTheTicketsIsRefusedNamingBothTeams() {
		var resolution = names.resolve("RET-1042", ofIdentity, null, "Zofia Wrona", null);

		assertThat(resolution).isEqualTo(new Refused(new TicketAssignment.NotAssigned("RET-1042 belongs to the "
				+ "Identity team, and the assignee is in the Billing team. Nothing was assigned: ask the user whether "
				+ "to move the ticket to the Billing team.")));
	}

	/// Once the user has said to move the ticket, the model names the team, and the ticket goes with the assignee.
	@Test
	void anAssigneeNamedWithTheirTeamMovesTheTicketToIt() {
		var resolution = names.resolve("RET-1042", ofIdentity, "Billing", "Zofia Wrona", null);

		assertThat(resolution).isEqualTo(new Assign(billing, new Field.Present<>(zofia.id())));
	}

	@Test
	void nobodyRemovesTheAssigneeAndKeepsTheTeam() {
		var resolution = names.resolve("RET-1042", ofIdentity, null, "nobody", null);

		assertThat(resolution).isEqualTo(new Assign(null, new Field.Cleared<>()));
	}

	/// The assignee must belong to the ticket's team, so a namesake in another team leaves no choice to ask about.
	@Test
	void aNameMatchingAMemberOfTheTicketsTeamPicksThemOverANamesakeInAnotherTeam() {
		var resolution = names.resolve("RET-1042", ofIdentity, null, "Anna", null);

		assertThat(resolution).isEqualTo(new Assign(null, new Field.Present<>(annaKowalska.id())));
	}

	@Test
	void aNameNobodyVisibleHasIsReported() {
		var resolution = names.resolve("RET-1042", null, null, "Ola Mak", null);

		assertThat(resolution).isEqualTo(new Refused(new TicketAssignment.NotAssigned("No support staff member named "
				+ "'Ola Mak' you can see.")));
	}

	@Test
	void meWithATeamTheCallerIsNotInIsRefused() {
		var resolution = names.resolve("RET-1042", ofIdentity, "Billing", "me", null);

		assertThat(resolution).isEqualTo(new Refused(new TicketAssignment.NotAssigned("You are not a member of the "
				+ "Billing team.")));
	}

	@Test
	void neitherATeamNorAnAssigneeAsksForOne() {
		var resolution = names.resolve("RET-1042", ofIdentity, null, " ", null);

		assertThat(resolution).isEqualTo(new Refused(new TicketAssignment.NotAssigned("Name a team, an assignee "
				+ "or both.")));
	}

	/// The model read the person in a tool result (chat ADR 0009), so a namesake in the same team is no question.
	@Test
	void aPersonIsAssignedThoughANamesakeIsInTheSameTeam() {
		var namesake = member("Anna Kowalska");
		var twoAnnas = new AssigneeNames(me.id(), List.of(team(identity.id(), "Identity", me, annaKowalska, namesake)));

		var resolution = twoAnnas.resolve("RET-1042", ofIdentity, null, "Anna Kowalska", namesake.id());

		assertThat(resolution).isEqualTo(new Assign(null, new Field.Present<>(namesake.id())));
		assertThat(twoAnnas.resolve("RET-1042", ofIdentity, null, "Anna Kowalska", null)).isInstanceOfSatisfying(
				Refused.class, refused -> assertThat(refused.answer()).isInstanceOf(TicketAssignment.Ambiguous.class));
	}

	@Test
	void aPersonBringsTheirTeamToATicketThatHasNone() {
		var resolution = names.resolve("RET-1042", null, null, "Zofia Wrona", zofia.id());

		assertThat(resolution).isEqualTo(new Assign(billing, new Field.Present<>(zofia.id())));
	}

	@Test
	void aPersonOfAnotherTeamThanTheTicketsIsRefusedNamingBothTeams() {
		var resolution = names.resolve("RET-1042", ofIdentity, null, "Zofia Wrona", zofia.id());

		assertThat(resolution).isEqualTo(new Refused(new TicketAssignment.NotAssigned("RET-1042 belongs to the "
				+ "Identity team, and the assignee is in the Billing team. Nothing was assigned: ask the user whether "
				+ "to move the ticket to the Billing team.")));
	}

	@Test
	void aPersonOutsideTheTeamTheModelNamesIsRefusedByName() {
		var resolution = names.resolve("RET-1042", ofIdentity, "Billing", "Anna Kowalska", annaKowalska.id());

		assertThat(resolution).isEqualTo(new Refused(new TicketAssignment.NotAssigned("No support staff member named "
				+ "'Anna Kowalska' in the Billing team you can see.")));
	}

	/// A ticket's author is a person the model read too, but no support staff member: the refusal names them as a
	/// name nobody has is named, never by the id.
	@Test
	void aPersonWhoIsNoVisibleSupportStaffMemberIsRefusedByName() {
		var resolution = names.resolve("RET-1042", ofIdentity, null, "Ola Mak", UUID.randomUUID());

		assertThat(resolution).isEqualTo(new Refused(new TicketAssignment.NotAssigned("No support staff member named "
				+ "'Ola Mak' you can see.")));
	}

	/// A person may be named "Me": the placeholder says who they are, so they are not the signed-in user.
	@Test
	void aPersonWhoseNameIsAKeywordIsThatPerson() {
		var resolution = names.resolve("RET-1042", null, null, "nobody", zofia.id());

		assertThat(resolution).isEqualTo(new Assign(billing, new Field.Present<>(zofia.id())));
	}

	private static TeamMember member(String name) {
		return new TeamMember(UUID.randomUUID(), name);
	}

	private static Team team(String name, TeamMember... members) {
		return team(UUID.randomUUID(), name, members);
	}

	private static Team team(UUID id, String name, TeamMember... members) {
		return new Team(id, name, name + " team", false, List.of(members));
	}

}
