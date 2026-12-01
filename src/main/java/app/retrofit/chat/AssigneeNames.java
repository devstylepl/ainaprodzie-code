package app.retrofit.chat;

import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import app.retrofit.organization.Team;
import app.retrofit.organization.TeamMember;
import app.retrofit.ticket.NamedRef;
import app.retrofit.ticket.TicketChanges.Field;

/// The team and the assignee that the names the model passes to `assignTicket` stand for, among the teams the
/// signed-in user may see (chat ADR 0011), or the model's answer when they stand for none: the server never picks one
/// of several matches, and never moves a ticket to another team unasked. An assignee the model read as the
/// placeholder of a person arrives as that person, and passes the same checks as a name.
final class AssigneeNames {

	/// The `assignee` that names the signed-in user, who the model never identifies (chat ADR 0002).
	static final String ME = "me";

	/// The `assignee` that removes the ticket's assignee.
	static final String NOBODY = "nobody";

	private final UUID callerId;

	private final List<Team> visible;

	/// The names `callerId` may assign by: the teams `visible` to them, with their members.
	AssigneeNames(UUID callerId, List<Team> visible) {
		this.callerId = callerId;
		this.visible = List.copyOf(visible);
	}

	/// What to send for the ticket `reference` of the team `current`, given the `team` and the `assignee` the model
	/// named, either blank when it left them out. `person` is who the `assignee` is when the model passed the
	/// placeholder of a person (chat ADR 0009), and `null` when it passed a name to look up.
	Resolution resolve(String reference, @Nullable NamedRef current, @Nullable String team,
			@Nullable String assignee, @Nullable UUID person) {
		if (isBlank(team) && isBlank(assignee)) {
			return new Refused(new TicketAssignment.NotAssigned("Name a team, an assignee or both."));
		}
		try {
			var newTeam = isBlank(team) ? null : VisibleNames.resolve("team", team, visible, Team::name);
			if (isBlank(assignee)) {
				return new Assign(newTeam, new Field.Absent<>());
			}
			if (person == null && assignee.strip().equalsIgnoreCase(NOBODY)) {
				return new Assign(newTeam, new Field.Cleared<>());
			}
			var me = person == null && assignee.strip().equalsIgnoreCase(ME);
			var id = me ? callerId : person;
			var teams = newTeam == null ? teamsToSearch(current, assignee, id) : List.of(newTeam);
			return switch (person(assignee, id, me, teams)) {
				case Refused refused -> refused;
				case Member member -> assign(reference, current, newTeam, member, me);
			};
		}
		catch (UnresolvedCriterion ex) {
			return new Refused(new TicketAssignment.NotAssigned(ex.getMessage()));
		}
	}

	/// The ticket's own team `current` when one of its members has the name `assignee`, since the assignee must belong
	/// to it, and every visible team otherwise, so a name from another team is refused with both teams named. A
	/// person known by `id` has no namesake to prefer, so they are searched for in every visible team.
	private List<Team> teamsToSearch(@Nullable NamedRef current, String assignee, @Nullable UUID id) {
		if (id != null || current == null) {
			return visible;
		}
		var own = visible.stream().filter(team -> team.id().equals(current.id())).toList();
		var named = own.stream().flatMap(team -> team.members().stream()).toList();
		return VisibleNames.matches(assignee, named, TeamMember::name).isEmpty() ? visible : own;
	}

	/// The team the assignee `member` brings, or the refusal to move the ticket to it unasked.
	private static Resolution assign(String reference, @Nullable NamedRef current, @Nullable Team newTeam,
			Member member, boolean me) {
		if (newTeam != null) {
			return new Assign(newTeam, new Field.Present<>(member.id()));
		}
		if (current == null) {
			return new Assign(member.team(), new Field.Present<>(member.id()));
		}
		if (current.id().equals(member.team().id())) {
			return new Assign(null, new Field.Present<>(member.id()));
		}
		var who = me ? "you are" : "the assignee is";
		return new Refused(new TicketAssignment.NotAssigned(reference + " belongs to the " + current.name()
				+ " team, and " + who + " in the " + member.team().name() + " team. Nothing was assigned: ask the "
				+ "user whether to move the ticket to the " + member.team().name() + " team."));
	}

	/// The support staff member among the members of `teams` who has the `id`, or, without one, the name `assignee`.
	/// `me` says that the id is the caller's, for the wording of a refusal; any other is refused by name.
	private Person person(String assignee, @Nullable UUID id, boolean me, List<Team> teams) {
		var members = teams.stream()
				.flatMap(team -> team.members().stream().map(member -> new Member(member, team)))
				.toList();
		var matches = id != null
				? members.stream().filter(member -> member.id().equals(id)).toList()
				: VisibleNames.matches(assignee, members, Member::name);
		if (matches.size() == 1) {
			return matches.getFirst();
		}
		var where = teams.size() == 1 ? " in the " + teams.getFirst().name() + " team" : "";
		if (matches.isEmpty()) {
			return new Refused(new TicketAssignment.NotAssigned(me
					? "You are not a member of the " + teams.getFirst().name() + " team."
					: "No support staff member named '" + assignee + "'" + where + " you can see."));
		}
		return new Refused(new TicketAssignment.Ambiguous("'" + assignee + "' matches several support staff" + where
				+ " you can see. Nothing was assigned: ask the user which one.",
				matches.stream().map(member -> new TicketAssignment.Candidate(member.name(), member.id(),
						member.team().name()))
						.toList()));
	}

	private static boolean isBlank(@Nullable String value) {
		return value == null || value.isBlank();
	}

	/// What to send, or why nothing is sent.
	sealed interface Resolution {
	}

	/// The `team` to move the ticket to, or `null` to keep its own, and the `assignee` to set.
	record Assign(@Nullable Team team, Field<UUID> assignee) implements Resolution {
	}

	/// Nothing is sent; `answer` tells the model why, or asks it to ask the user.
	record Refused(TicketAssignment answer) implements Resolution, Person {
	}

	/// The support staff member an `assignee` names, or why there is none.
	private sealed interface Person {
	}

	private record Member(UUID id, String name, Team team) implements Person {

		Member(TeamMember member, Team team) {
			this(member.id(), member.name(), team);
		}

	}

}
