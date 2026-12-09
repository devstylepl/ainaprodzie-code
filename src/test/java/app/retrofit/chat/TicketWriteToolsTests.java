package app.retrofit.chat;

import static app.retrofit.chat.ScriptedChatModel.answer;
import static app.retrofit.chat.ScriptedChatModel.toolCall;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;

import app.retrofit.TestUsers.TestUser;
import app.retrofit.auth.Role;
import tools.jackson.databind.JsonNode;

/// The chat's write tools over the real server, with the [ScriptedChatModel] choosing the tool calls a model would,
/// and the ticket read back through the REST API (chat ADR 0011).
class TicketWriteToolsTests extends ChatServerContext {

	@Autowired
	ChatSettingStore settings;

	@BeforeEach
	void protectPersonalDataInTheApp() {
		settings.change(new ChatSettingsChange(false, false, true, true, "chat-gemini", null, null, null));
	}

	@Test
	void supportStaffAssignANewTicketToThemselvesAndItTakesTheirTeam() {
		var customer = login(users.create(Role.USER));
		var me = users.create(Role.SUPPORT);
		var session = login(me);
		var reference = raiseTicket(customer, "Export to PDF fails");
		model.script(toolCall("assignTicket", "{\"reference\":\"" + reference + "\",\"assignee\":\"me\"}"),
				answer("It is yours now."));

		var reply = ask(session, "Assign " + reference + " to me");

		assertThat(reply.names().subList(0, 2)).containsExactly("tool", "ticketChanged");
		assertThat(reply.names()).last().isEqualTo("done");
		assertThat(changedTickets(reply)).containsExactly(reference);
		var ticket = ticket(session, reference);
		assertThat(ticket.get("summary").get("assignee").get("id").asString()).isEqualTo(me.id().toString());
		assertThat(ticket.get("summary").get("team").get("id").asString()).isEqualTo(teamOf(me).toString());
		assertThat(changes(ticket)).extracting(change -> change.get("field").asString() + " by "
				+ change.get("actor").get("id").asString())
				.containsExactlyInAnyOrder("TEAM by " + me.id(), "ASSIGNEE by " + me.id());
	}

	/// The model reads the candidates' names as placeholders, as it reads every person a tool names.
	@Test
	void aNameOfSeveralSupportStaffAnswersWithTheCandidatesAndAssignsNobody() {
		var customer = login(users.create(Role.USER));
		var session = login(users.create(Role.SUPPORT));
		var first = users.create(Role.SUPPORT);
		var second = users.create(Role.SUPPORT);
		var surname = unique("Lis");
		var firstName = name(first, "Marek " + surname);
		var secondName = name(second, "Marta " + surname);
		var reference = raiseTicket(customer, "Gantt export is blank");

		var reply = assign(session, reference, null, surname);

		var result = toolResult();
		assertThat(result.get("message").asString()).isEqualTo("'" + surname + "' matches several support staff "
				+ "you can see. Nothing was assigned: ask the user which one.");
		assertThat(result.get("candidates").valueStream().map(candidate -> candidate.get("team").asString()))
				.containsExactlyInAnyOrder(teamName(first), teamName(second));
		assertThat(result.get("candidates").valueStream().map(candidate -> candidate.get("assignee").asString()))
				.allMatch(assignee -> assignee.matches("<PERSON_\\d+>"));
		assertThat(model.toolResults().getFirst()).doesNotContain(firstName, secondName);
		assertThat(changedTickets(reply)).isEmpty();
		assertThat(changes(ticket(session, reference))).isEmpty();
	}

	/// The model read each of them in the ticket, so it passes a person, not a name to look up (chat ADR 0009).
	@Test
	void thePersonTheModelReadInAToolResultIsAssignedThoughANamesakeIsVisible() {
		var customer = login(users.create(Role.USER));
		var session = login(users.create(Role.SUPPORT));
		var sam = users.create(Role.SUPPORT);
		var namesake = users.create(Role.SUPPORT);
		var name = name(sam, name(namesake, unique("Sam Lee")));
		var reference = raiseTicket(customer, "Gantt export is blank");
		comment(login(sam), reference, "Which browser?", false);
		comment(login(namesake), reference, "And which plan?", false);
		model.script(toolCall("getTicket", "{\"reference\":\"" + reference + "\"}"),
				toolCall("assignTicket", "{\"reference\":\"" + reference + "\",\"assignee\":\"<PERSON_3>\"}"),
				answer("It is <PERSON_3>'s now."));

		var reply = ask(session, "Assign " + reference + " to whoever commented last");

		var read = JSON.readTree(model.toolResults().getFirst());
		assertThat(read.get("latestComments").valueStream().map(comment -> comment.get("author").asString()))
				.containsExactly("<PERSON_2>", "<PERSON_3>");
		assertThat(reply.events("tool").get(1).data().get("arguments").get("assignee").asString()).isEqualTo(name);
		assertThat(reply.text()).isEqualTo("It is " + name + "'s now.");
		assertThat(ticket(session, reference).get("summary").get("assignee").get("id").asString())
				.isEqualTo(namesake.id().toString());
	}

	/// As a colleague in the conversation would understand it: the one Sam Lee they have just read about.
	@Test
	void aNameTheUserTypesIsThePersonAToolResultGaveByIt() {
		var customer = login(users.create(Role.USER));
		var session = login(users.create(Role.SUPPORT));
		var sam = users.create(Role.SUPPORT);
		var name = name(sam, name(users.create(Role.SUPPORT), unique("Sam Lee")));
		var reference = raiseTicket(customer, "Gantt export is blank");
		comment(login(sam), reference, "Which browser?", false);
		var conversation = UUID.randomUUID();
		model.script(toolCall("getTicket", "{\"reference\":\"" + reference + "\"}"), answer("One comment."));
		ask(session, conversation, "What is " + reference + "?");
		model.script(toolCall("assignTicket", "{\"reference\":\"" + reference + "\",\"assignee\":\"<PERSON_2>\"}"),
				answer("Done."));

		ask(session, conversation, "Assign it to " + name);

		assertThat(model.prompts().getFirst().getUserMessage().getText()).endsWith("Assign it to <PERSON_2>");
		assertThat(ticket(session, reference).get("summary").get("assignee").get("id").asString())
				.isEqualTo(sam.id().toString());
	}

	/// The directory gives the one person who has the name, so the model passes the person, not a name to look up.
	@Test
	void aNameTheUserTypesFirstIsThePersonOfTheDirectoryWhoHasIt() {
		var customer = login(users.create(Role.USER));
		var session = login(users.create(Role.SUPPORT));
		var sam = users.create(Role.SUPPORT);
		var name = name(sam, unique("Sam Lee"));
		var reference = raiseTicket(customer, "Gantt export is blank");
		model.script(toolCall("assignTicket", "{\"reference\":\"" + reference + "\",\"assignee\":\"<PERSON_1>\"}"),
				answer("Done."));

		ask(session, "Assign " + reference + " to " + name);

		assertThat(model.prompts().getFirst().getUserMessage().getText())
				.endsWith("Assign " + reference + " to <PERSON_1>");
		assertThat(toolResult().get("ticket").get("assignee").asString()).isEqualTo("<PERSON_1>");
		assertThat(ticket(session, reference).get("summary").get("assignee").get("id").asString())
				.isEqualTo(sam.id().toString());
	}

	/// The directory holds customers too, and a person it gives passes the checks a name passes.
	@Test
	void aCustomerTheUserNamesFirstIsRefusedAsAnAssignee() {
		var name = unique("Cara Client");
		users.create(Role.USER, name);
		var session = login(users.create(Role.SUPPORT));
		var reference = raiseTicket(login(users.create(Role.USER)), "Gantt export is blank");
		model.script(toolCall("assignTicket", "{\"reference\":\"" + reference + "\",\"assignee\":\"<PERSON_1>\"}"),
				answer("I cannot."));

		var reply = ask(session, "Assign " + reference + " to " + name);

		assertThat(toolResult().get("message").asString())
				.isEqualTo("No support staff member named '<PERSON_1>' you can see.");
		assertThat(changedTickets(reply)).isEmpty();
		assertThat(ticket(session, reference).get("summary").get("assignee").isNull()).isTrue();
	}

	/// The user did not say which of the two they mean, so the name is looked up and the model asks, reading each
	/// candidate as the person it already knows.
	@Test
	void aNameTheUserTypesThatTwoPeopleOfTheToolResultsShareIsLookedUp() {
		var customer = login(users.create(Role.USER));
		var session = login(users.create(Role.SUPPORT));
		var sam = users.create(Role.SUPPORT);
		var namesake = users.create(Role.SUPPORT);
		var name = name(sam, name(namesake, unique("Sam Lee")));
		var reference = raiseTicket(customer, "Gantt export is blank");
		comment(login(sam), reference, "Which browser?", false);
		comment(login(namesake), reference, "And which plan?", false);
		var conversation = UUID.randomUUID();
		model.script(toolCall("getTicket", "{\"reference\":\"" + reference + "\"}"), answer("Two comments."));
		ask(session, conversation, "What is " + reference + "?");
		model.script(toolCall("assignTicket", "{\"reference\":\"" + reference + "\",\"assignee\":\"<PERSON_4>\"}"),
				answer("Which one?"));

		var reply = ask(session, conversation, "Assign it to " + name);

		assertThat(model.prompts().getFirst().getUserMessage().getText()).endsWith("Assign it to <PERSON_4>");
		var result = toolResult();
		assertThat(result.get("message").asString()).isEqualTo("'<PERSON_4>' matches several support staff you can "
				+ "see. Nothing was assigned: ask the user which one.");
		assertThat(result.get("candidates").valueStream().map(candidate -> candidate.get("assignee").asString()))
				.containsExactlyInAnyOrder("<PERSON_2>", "<PERSON_3>");
		assertThat(changedTickets(reply)).isEmpty();
	}

	/// The model reads each candidate as a person, so the one the user picks needs no second look-up by name.
	@Test
	void theCandidateTheModelPassesBackIsAssigned() {
		var customer = login(users.create(Role.USER));
		var session = login(users.create(Role.SUPPORT));
		var sam = users.create(Role.SUPPORT);
		var namesake = users.create(Role.SUPPORT);
		var name = name(sam, name(namesake, unique("Sam Lee")));
		var reference = raiseTicket(customer, "Gantt export is blank");
		var conversation = UUID.randomUUID();
		assign(session, conversation, reference, name);
		var picked = toolResult().get("candidates").valueStream()
				.filter(candidate -> candidate.get("team").asString().equals(teamName(namesake)))
				.map(candidate -> candidate.get("assignee").asString())
				.toList();

		assign(session, conversation, reference, picked.getFirst());

		assertThat(picked).hasSize(1);
		assertThat(ticket(session, reference).get("summary").get("assignee").get("id").asString())
				.isEqualTo(namesake.id().toString());
	}

	/// A ticket's author is a person the model read too, and no support staff member.
	@Test
	void aPersonWhoIsNoSupportStaffMemberIsRefusedByNameWhichTheModelReadsAsTheirPlaceholder() {
		var author = users.create(Role.USER);
		var session = login(users.create(Role.SUPPORT));
		var reference = raiseTicket(login(author), "Gantt export is blank");
		model.script(toolCall("getTicket", "{\"reference\":\"" + reference + "\"}"),
				toolCall("assignTicket", "{\"reference\":\"" + reference + "\",\"assignee\":\"<PERSON_1>\"}"),
				answer("I cannot."));

		var reply = ask(session, "Assign " + reference + " to its author");

		assertThat(JSON.readTree(model.toolResults().getLast()).get("message").asString())
				.isEqualTo("No support staff member named '<PERSON_1>' you can see.");
		assertThat(model.toolResults().getLast()).doesNotContain(author.id().toString());
		assertThat(changedTickets(reply)).isEmpty();
	}

	/// The ids travel in the tools' results for the app alone (chat ADR 0009).
	@Test
	void theModelReadsNoUserIdWhetherTheAppProtectsPersonalDataOrNot() {
		var author = users.create(Role.USER);
		var me = users.create(Role.SUPPORT);
		var session = login(me);
		var reference = raiseTicket(login(author), "Gantt export is blank");
		comment(session, reference, "Which browser?", false);
		for (var protect : List.of(true, false)) {
			settings.change(new ChatSettingsChange(false, false, true, protect, "chat-gemini", null, null, null));
			model.script(toolCall("searchTickets", "{}"),
					toolCall("assignTicket", "{\"reference\":\"" + reference + "\",\"assignee\":\"me\"}"),
					toolCall("getTicket", "{\"reference\":\"" + reference + "\"}"), answer("Done."));

			ask(session, "Take " + reference);

			assertThat(model.toolResults()).hasSize(3).allSatisfy(result -> assertThat(result)
					.doesNotContain(author.id().toString(), me.id().toString(), "Id\""));
		}
	}

	/// Without the app's masking there are no placeholders: the model passes names, which are looked up (chat ADR
	/// 0018).
	@Test
	void withoutPresidioInTheAppAnAssigneeIsLookedUpByName() {
		settings.change(new ChatSettingsChange(false, false, true, false, "chat-gemini", null, null, null));
		var customer = login(users.create(Role.USER));
		var session = login(users.create(Role.SUPPORT));
		var sam = users.create(Role.SUPPORT);
		var name = name(sam, unique("Sam Lee"));
		var reference = raiseTicket(customer, "Gantt export is blank");
		comment(login(sam), reference, "Which browser?", false);
		model.script(toolCall("getTicket", "{\"reference\":\"" + reference + "\"}"),
				toolCall("assignTicket", "{\"reference\":\"" + reference + "\",\"assignee\":\"" + name + "\"}"),
				answer("Done."));

		ask(session, "Assign " + reference + " to whoever commented last");

		assertThat(JSON.readTree(model.toolResults().getFirst()).get("latestComments").get(0).get("author").asString())
				.isEqualTo(name);
		assertThat(ticket(session, reference).get("summary").get("assignee").get("id").asString())
				.isEqualTo(sam.id().toString());

		name(users.create(Role.SUPPORT), name);
		assign(session, raiseTicket(customer, "Board export is blank"), null, name);

		assertThat(JSON.readTree(model.toolResults().getFirst()).get("message").asString()).isEqualTo("'" + name
				+ "' matches several support staff you can see. Nothing was assigned: ask the user which one.");
	}

	@Test
	void aClosedTicketIsNotAssigned() {
		var customer = login(users.create(Role.USER));
		var session = login(users.create(Role.SUPPORT));
		var reference = raiseTicket(customer, "Withdrawn: the export works after all");
		close(customer, reference);

		var reply = assign(session, reference, null, "me");

		assertThat(toolResult().get("message").asString())
				.isEqualTo(reference + " is closed, so you cannot assign it. Nothing was assigned.");
		assertThat(changedTickets(reply)).isEmpty();
		assertThat(ticket(session, reference).get("summary").get("assignee").isNull()).isTrue();
	}

	/// The tool proposes and writes nothing, and the model reads that the user decides on the card (chat ADR 0012).
	@Test
	void closeTicketProposesTheCloseAndTellsTheModelNothingWasDone() {
		var session = login(users.create(Role.USER));
		var reference = raiseTicket(session, "Export to PDF fails");
		model.script(toolCall("closeTicket", "{\"reference\":\"" + reference + "\"}"), answer("Confirm it."));

		var reply = ask(session, "Close " + reference);

		assertThat(reply.names()).containsSubsequence("tool", "confirmation", "done");
		assertThat(toolResult().get("message").asString()).isEqualTo("Nothing has been closed yet: the user confirms "
				+ "or rejects closing " + reference + " on a card.");
		assertThat(changedTickets(reply)).isEmpty();
		assertThat(ticket(session, reference).get("summary").get("status").asString()).isEqualTo("NEW");
	}

	/// Support staff close only a resolved ticket, and the chat cannot resolve one (chat ADR 0011).
	@Test
	void supportStaffAskingToCloseATicketThatIsNotResolvedAreRefusedWithoutAProposal() {
		var customer = login(users.create(Role.USER));
		var session = login(users.create(Role.SUPPORT));
		var reference = raiseTicket(customer, "Export to PDF fails");
		model.script(toolCall("closeTicket", "{\"reference\":\"" + reference + "\"}"), answer("I cannot."));

		var reply = ask(session, "Close " + reference);

		assertThat(toolResult().get("message").asString()).isEqualTo("Support staff close only a resolved ticket, "
				+ "and " + reference + " is not resolved: the user can resolve it on the ticket's page. Nothing was "
				+ "proposed.");
		assertThat(reply.names()).doesNotContain("confirmation");
	}

	/// A customer may read every ticket of their organization, but close only those they raised (ADR 0004).
	@Test
	void aCustomerAskingToCloseAColleaguesTicketIsRefusedWithoutAProposal() {
		var author = users.create(Role.USER);
		var colleague = users.create(Role.USER);
		joinOrganization(colleague, author);
		var reference = raiseTicket(login(author), "Export to PDF fails");
		var session = login(colleague);
		model.script(toolCall("closeTicket", "{\"reference\":\"" + reference + "\"}"), answer("I cannot."));

		var reply = ask(session, "Close " + reference);

		assertThat(toolResult().get("message").asString())
				.isEqualTo("Only the author of " + reference + " or support staff may close it. Nothing was proposed.");
		assertThat(reply.names()).doesNotContain("confirmation");
	}

	@Test
	void aClosedTicketIsNotProposedForClosing() {
		var session = login(users.create(Role.USER));
		var reference = raiseTicket(session, "Withdrawn: the export works after all");
		close(session, reference);
		model.script(toolCall("closeTicket", "{\"reference\":\"" + reference + "\"}"), answer("It is closed."));

		var reply = ask(session, "Close " + reference);

		assertThat(toolResult().get("message").asString())
				.isEqualTo(reference + " is already closed. Nothing was proposed.");
		assertThat(reply.names()).doesNotContain("confirmation");
	}

	@Test
	void raiseTicketProposesTheTicketAndTellsTheModelNothingWasDone() {
		var session = login(users.create(Role.USER));
		model.script(toolCall("raiseTicket", "{\"title\":\"Export to PDF fails\",\"description\":\"It stops.\"}"),
				answer("Confirm it."));

		var reply = ask(session, "Raise a ticket about the PDF export");

		assertThat(reply.names()).containsSubsequence("tool", "confirmation", "done");
		assertThat(toolResult().get("message").asString())
				.isEqualTo("Nothing has been raised yet: the user confirms or rejects the new ticket on a card.");
	}

	@Test
	void onlyCustomersAreGivenRaiseTicketAndOnlySupportStaffAssignTicket() {
		var customer = login(users.create(Role.USER));
		var support = login(users.create(Role.SUPPORT));

		var customerTools = toolsSentWith(customer);
		var supportTools = toolsSentWith(support);

		assertThat(customerTools).containsExactly("addComment", "closeTicket", "getTicket", "raiseTicket",
				"searchKnowledge", "searchTickets");
		assertThat(supportTools).containsExactly("addComment", "assignTicket", "closeTicket", "getTicket",
				"searchKnowledge", "searchTickets");
	}

	/// Each state of the switch has one sorted list of tools per role, so the requests' prefix changes once per flip
	/// (chat ADRs 0008 and 0022).
	@Test
	void whileTheActionsAreStoppedAQuestionIsGivenTheReadToolsAloneUntilTheyAreAllowedAgain() {
		var customer = login(users.create(Role.USER));
		var support = login(users.create(Role.SUPPORT));
		storeActionsStopped(true);

		assertThat(toolsSentWith(customer)).containsExactly("getTicket", "searchKnowledge", "searchTickets");
		assertThat(toolsSentWith(support)).containsExactly("getTicket", "searchKnowledge", "searchTickets");

		storeActionsStopped(false);

		assertThat(toolsSentWith(customer)).containsExactly("addComment", "closeTicket", "getTicket", "raiseTicket",
				"searchKnowledge", "searchTickets");
		assertThat(toolsSentWith(support)).containsExactly("addComment", "assignTicket", "closeTicket", "getTicket",
				"searchKnowledge", "searchTickets");
	}

	/// A tool the model is not given is one no prompt injection can make it call: the chat runs only the tools of the
	/// request, so the turn fails instead (chat ADR 0022).
	@Test
	void whileTheActionsAreStoppedAWriteToolTheModelCallsAnywayFailsTheTurnAndWritesNothing() {
		var customer = login(users.create(Role.USER));
		var session = login(users.create(Role.SUPPORT));
		var reference = raiseTicket(customer, "Export to PDF fails");
		storeActionsStopped(true);
		model.script(toolCall("assignTicket", "{\"reference\":\"" + reference + "\",\"assignee\":\"me\"}"),
				answer("It is yours now."));

		var reply = ask(session, "Assign " + reference + " to me");

		assertThat(reply.events()).last().satisfies(event -> {
			assertThat(event.name()).isEqualTo("error");
			assertThat(event.data().get("code").asString()).isEqualTo("failed");
		});
		assertThat(reply.names()).doesNotContain("ticketChanged");
		assertThat(ticket(session, reference).get("summary").get("assignee").isNull()).isTrue();
	}

	/// A customer adds only public comments, so the model is not even given the choice (chat ADR 0011).
	@Test
	void onlySupportStaffsAddCommentHasARequiredInternal() {
		var customer = login(users.create(Role.USER));
		var support = login(users.create(Role.SUPPORT));

		var customerSchema = JSON.readTree(addCommentSentWith(customer).inputSchema());
		var supportSchema = JSON.readTree(addCommentSentWith(support).inputSchema());

		assertThat(customerSchema.get("properties").propertyNames()).containsExactlyInAnyOrder("reference", "body");
		assertThat(supportSchema.get("properties").propertyNames())
				.containsExactlyInAnyOrder("reference", "body", "internal");
		assertThat(supportSchema.get("required").valueStream().map(JsonNode::asString)).contains("internal");
	}

	/// The tool asks the ticket policy before it proposes, so the user never gets a card the command would refuse.
	@Test
	void aCustomersCommentOnAClosedTicketIsNotProposed() {
		var session = login(users.create(Role.USER));
		var reference = raiseTicket(session, "Withdrawn: the export works after all");
		close(session, reference);
		model.script(toolCall("addComment", "{\"reference\":\"" + reference + "\",\"body\":\"It fails again.\"}"),
				answer("It is closed."));

		var reply = ask(session, "Tell them it fails again");

		assertThat(toolResult().get("message").asString())
				.isEqualTo(reference + " is closed, so you cannot comment on it. Nothing was proposed.");
		assertThat(reply.names()).doesNotContain("confirmation");
	}

	/// A comment whose audience the model left out is not proposed as a public one by default.
	@Test
	void supportStaffsCommentWithoutInternalIsNotProposed() {
		var customer = login(users.create(Role.USER));
		var session = login(users.create(Role.SUPPORT));
		var reference = raiseTicket(customer, "Export to PDF fails");
		model.script(toolCall("addComment", "{\"reference\":\"" + reference + "\",\"body\":\"On it.\"}"),
				answer("Public or internal?"));

		var reply = ask(session, "Tell them we are on it");

		assertThat(toolResult().get("message").asString()).isEqualTo("Nothing was proposed: say whether it is an "
				+ "internal note or a public comment, and ask the user if they did not say.");
		assertThat(reply.names()).doesNotContain("confirmation");
	}

	/// Asks to assign `reference` with the model calling `assignTicket` with `team` and `assignee`, either left out
	/// when `null`.
	private Reply assign(String session, String reference, @Nullable String team, @Nullable String assignee) {
		return assign(session, UUID.randomUUID(), reference, team, assignee);
	}

	private Reply assign(String session, UUID conversation, String reference, String assignee) {
		return assign(session, conversation, reference, null, assignee);
	}

	private Reply assign(String session, UUID conversation, String reference, @Nullable String team,
			@Nullable String assignee) {
		var arguments = new LinkedHashMap<String, String>();
		arguments.put("reference", reference);
		if (team != null) {
			arguments.put("team", team);
		}
		if (assignee != null) {
			arguments.put("assignee", assignee);
		}
		model.script(toolCall("assignTicket", JSON.writeValueAsString(arguments)), answer("Done."));
		var reply = ask(session, conversation, "Assign " + reference);
		assertThat(reply.names()).last().isEqualTo("done");
		return reply;
	}

	/// The names of the tools the model is sent with a question of the user signed in with `session`.
	private List<String> toolsSentWith(String session) {
		return definitionsSentWith(session).stream().map(ToolDefinition::name).toList();
	}

	private ToolDefinition addCommentSentWith(String session) {
		return definitionsSentWith(session).stream().filter(tool -> tool.name().equals("addComment")).findFirst()
				.orElseThrow();
	}

	private List<ToolDefinition> definitionsSentWith(String session) {
		model.script(answer("Hello."));
		ask(session, "Hello");
		return ((ToolCallingChatOptions) model.prompts().getFirst().getOptions()).getToolCallbacks().stream()
				.map(ToolCallback::getToolDefinition)
				.toList();
	}

	/// Closes a ticket just raised, at its first version, as its author signed in with `session`.
	private void close(String session, String reference) {
		var csrf = primeCsrf();
		var response = http().post().uri("/api/tickets/{reference}/close", reference)
				.header("X-XSRF-TOKEN", csrf.header())
				.header(HttpHeaders.COOKIE, csrf.cookie() + "; SESSION=" + session)
				.header(HttpHeaders.IF_MATCH, "\"0\"")
				.retrieve()
				.toBodilessEntity();
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
	}

	/// The tool result the model read.
	private JsonNode toolResult() {
		return JSON.readTree(model.toolResults().getFirst());
	}

	/// Gives `user` the display name `name`, and returns it.
	private String name(TestUser user, String name) {
		jdbc.sql("UPDATE app_user SET display_name = :name WHERE id = :id").param("name", name)
				.param("id", user.id()).update();
		return name;
	}

	/// The references of the reply's `ticketChanged` events, in order.
	private static List<String> changedTickets(Reply reply) {
		return reply.events().stream().filter(event -> event.name().equals("ticketChanged"))
				.map(event -> event.data().get("reference").asString())
				.toList();
	}

	/// The changes after the ticket was raised.
	private static List<JsonNode> changes(JsonNode ticket) {
		return ticket.get("history").valueStream().filter(entry -> !entry.get("field").asString().equals("CREATED"))
				.toList();
	}

	/// Moves `customer` into the organization of `colleague`.
	private void joinOrganization(TestUser customer, TestUser colleague) {
		jdbc.sql("""
				UPDATE app_user SET organization_id = (SELECT organization_id FROM app_user WHERE id = :colleagueId)
				WHERE id = :id""").param("colleagueId", colleague.id()).param("id", customer.id()).update();
	}

	private String teamName(TestUser support) {
		return jdbc.sql("SELECT t.name FROM team t JOIN app_user u ON u.team_id = t.id WHERE u.id = :id")
				.param("id", support.id())
				.query(String.class)
				.single();
	}

	private UUID teamOf(TestUser support) {
		return jdbc.sql("SELECT team_id FROM app_user WHERE id = :id").param("id", support.id()).query(UUID.class)
				.single();
	}

}
