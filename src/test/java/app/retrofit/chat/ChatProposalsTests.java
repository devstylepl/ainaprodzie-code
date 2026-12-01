package app.retrofit.chat;

import static app.retrofit.chat.ScriptedChatModel.after;
import static app.retrofit.chat.ScriptedChatModel.answer;
import static app.retrofit.chat.ScriptedChatModel.toolCall;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import app.retrofit.ShiftableClock;
import app.retrofit.TestUsers.TestUser;
import app.retrofit.auth.Role;
import tools.jackson.databind.JsonNode;

/// The writes the chat only proposes, which run once the user confirms them on the card (chat ADR 0012): the
/// [ScriptedChatModel] calls the tool a model would, the user answers through the proposal endpoints, and the ticket
/// is read back through the REST API. The lifecycle of a proposed action on its own is tested in
/// [ProposedActionsTests]; these pin the commands a confirmation runs and the conversation a decision reaches.
class ChatProposalsTests extends ChatServerContext {

	@Autowired
	ShiftableClock clock;

	@Autowired
	ChatService chat;

	@Value("${retrofit.chat.conversation-idle-timeout}")
	Duration idleTimeout;

	@AfterEach
	void resetTheClock() {
		clock.reset();
	}

	@Test
	void aConfirmedCloseClosesTheTicketAsTheUser() {
		var author = users.create(Role.USER);
		var session = login(author);
		var reference = raiseTicket(session, "Export to PDF fails");
		var conversationId = UUID.randomUUID();

		var proposal = proposeClose(session, conversationId, reference, null);

		assertThat(proposal.get("action").get("operation").asString()).isEqualTo("close");
		assertThat(proposal.get("action").get("reference").asString()).isEqualTo(reference);
		assertThat(status(session, reference)).isEqualTo("NEW");

		var outcome = confirm(session, conversationId, proposal);

		assertThat(outcome.get("type").asString()).isEqualTo("done");
		assertThat(outcome.get("reference").asString()).isEqualTo(reference);
		var ticket = ticket(session, reference);
		assertThat(ticket.get("summary").get("status").asString()).isEqualTo("CLOSED");
		assertThat(changes(ticket)).extracting(change -> change.get("field").asString() + " by "
				+ change.get("actor").get("id").asString())
				.contains("STATUS by " + author.id());
	}

	@Test
	void aTicketThatChangedSinceTheProposalIsAConflictAndStaysOpen() {
		var author = login(users.create(Role.USER));
		var support = login(users.create(Role.SUPPORT));
		var reference = raiseTicket(author, "Export to PDF fails");
		var conversationId = UUID.randomUUID();
		var proposal = proposeClose(author, conversationId, reference, null);
		comment(support, reference, "Could you send the exported file?", false);

		var outcome = confirm(author, conversationId, proposal);

		assertThat(outcome.get("type").asString()).isEqualTo("conflict");
		assertThat(status(author, reference)).isNotEqualTo("CLOSED");
	}

	/// A ticket leaves RESOLVED only with a new version, and the version is checked before the status (ADR 0003), so
	/// the card says the ticket changed; asked again, the tool refuses up front.
	@Test
	void supportStaffConfirmingACloseOfATicketThatLeftResolvedMeetAConflict() {
		var author = login(users.create(Role.USER));
		var support = login(users.create(Role.SUPPORT));
		var reference = raiseTicket(author, "Export to PDF fails");
		edit(support, reference, Map.of("status", "RESOLVED", "resolution", "Fixed in 4.2."));
		var conversationId = UUID.randomUUID();
		var proposal = proposeClose(support, conversationId, reference, null);
		edit(support, reference, Map.of("status", "IN_PROGRESS"));

		var outcome = confirm(support, conversationId, proposal);

		assertThat(outcome.get("type").asString()).isEqualTo("conflict");
		assertThat(status(support, reference)).isEqualTo("IN_PROGRESS");
	}

	@Test
	void aCloseTheValidationRefusesAnswersRefusedWithItsCode() {
		var session = login(users.create(Role.USER));
		var reference = raiseTicket(session, "Export to PDF fails");
		var conversationId = UUID.randomUUID();
		var proposal = proposeClose(session, conversationId, reference, "x".repeat(2001));

		var outcome = confirm(session, conversationId, proposal);

		assertThat(outcome.get("type").asString()).isEqualTo("refused");
		assertThat(outcome.get("code").asString()).isEqualTo("validation");
		assertThat(status(session, reference)).isEqualTo("NEW");
	}

	/// A comment takes no version, so a ticket closed since the proposal is refused by its status (ADR 0003).
	@Test
	void aCommentConfirmedAfterTheTicketWasClosedAnswersRefusedWithItsCode() {
		var session = login(users.create(Role.USER));
		var reference = raiseTicket(session, "Export to PDF fails");
		var conversationId = UUID.randomUUID();
		var proposal = proposeComment(session, conversationId, Map.of("reference", reference, "body", "It fails."));
		var closingConversationId = UUID.randomUUID();
		confirm(session, closingConversationId, proposeClose(session, closingConversationId, reference, null));

		var outcome = confirm(session, conversationId, proposal);

		assertThat(outcome.get("type").asString()).isEqualTo("refused");
		assertThat(outcome.get("code").asString()).isEqualTo("ticket/closed");
		assertThat(commentBodies(session, reference)).isEmpty();
	}

	/// The switch is read at the click, so a card proposed before the actions were stopped is refused too (chat ADR
	/// 0022).
	@Test
	void whileTheActionsAreStoppedAConfirmationIsRefusedAndARejectionStillWorks() {
		var session = login(users.create(Role.USER));
		var reference = raiseTicket(session, "Export to PDF fails");
		var conversationId = UUID.randomUUID();
		var close = proposeClose(session, conversationId, reference, null);
		var comment = proposeComment(session, conversationId, Map.of("reference", reference, "body", "It fails."));
		storeActionsStopped(true);

		var confirmed = confirm(session, conversationId, close);
		var rejected = reject(session, conversationId, comment);

		assertThat(confirmed.get("type").asString()).isEqualTo("refused");
		assertThat(confirmed.get("code").asString()).isEqualTo("chat-actions-stopped");
		assertThat(rejected.get("type").asString()).isEqualTo("rejected");
		assertThat(status(session, reference)).isEqualTo("NEW");
		assertThat(commentBodies(session, reference)).isEmpty();
	}

	/// A refusal is final, like every outcome, and the next turn knows it from the note of a refusal (chat ADRs 0012
	/// and 0022).
	@Test
	void onceTheActionsAreAllowedAgainARefusedCardStaysRefusedAndTheNextCardCanBeConfirmed() {
		var session = login(users.create(Role.USER));
		var reference = raiseTicket(session, "Export to PDF fails");
		var conversationId = UUID.randomUUID();
		var refused = proposeClose(session, conversationId, reference, null);
		storeActionsStopped(true);
		confirm(session, conversationId, refused);
		storeActionsStopped(false);

		var again = confirm(session, conversationId, refused);
		var next = proposeClose(session, conversationId, reference, null);

		assertThat(again.get("type").asString()).isEqualTo("refused");
		assertThat(again.get("code").asString()).isEqualTo("chat-actions-stopped");
		assertThat(userMessages(model.prompts().getFirst())).contains("<note>The user confirmed closing " + reference
				+ ", but it was refused (chat-actions-stopped), so nothing was done.</note>");
		assertThat(status(session, reference)).isEqualTo("NEW");
		assertThat(confirm(session, conversationId, next).get("type").asString()).isEqualTo("done");
		assertThat(status(session, reference)).isEqualTo("CLOSED");
	}

	/// The card names the ticket by what the tool read as the user, not by the reference alone (chat ADR 0012).
	@Test
	void aProposedCloseCarriesTheTicketsTitleAndStatusAsRead() {
		var author = login(users.create(Role.USER));
		var support = login(users.create(Role.SUPPORT));
		var reference = raiseTicket(author, "Export to PDF fails");
		edit(support, reference, Map.of("status", "RESOLVED", "resolution", "Fixed in 4.2."));

		var action = proposeClose(support, UUID.randomUUID(), reference, null).get("action");

		assertThat(action.get("title").asString()).isEqualTo("Export to PDF fails");
		assertThat(action.get("status").asString()).isEqualTo("RESOLVED");
		assertThat(action.get("resolution").isNull()).isTrue();
	}

	/// The next turn knows the decision from a note in memory, which the model reads without being called for it.
	@Test
	void aRejectedCloseWritesNothingAnswersRejectedAndTheNextTurnKnowsIt() {
		var session = login(users.create(Role.USER));
		var reference = raiseTicket(session, "Export to PDF fails");
		var conversationId = UUID.randomUUID();
		var proposal = proposeClose(session, conversationId, reference, null);

		var outcome = reject(session, conversationId, proposal);

		assertThat(outcome.get("type").asString()).isEqualTo("rejected");
		assertThat(confirm(session, conversationId, proposal).get("type").asString()).isEqualTo("rejected");
		assertThat(status(session, reference)).isEqualTo("NEW");
		model.script(answer("It stays open."));
		ask(session, conversationId, "Is it still open?");
		assertThat(userMessages(model.prompts().getFirst()))
				.contains("<note>The user rejected closing " + reference + ", so nothing was done.</note>");
	}

	@Test
	void aRejectionOfAnUnknownProposalOrOfAForgottenConversationAnswersExpired() {
		var session = login(users.create(Role.USER));
		var reference = raiseTicket(session, "Export to PDF fails");
		var conversationId = UUID.randomUUID();
		var proposal = proposeClose(session, conversationId, reference, null);
		var unknown = JSON.createObjectNode().put("proposalId", UUID.randomUUID().toString());

		assertThat(reject(session, conversationId, unknown).get("type").asString()).isEqualTo("expired");
		forget(session, conversationId);
		assertThat(reject(session, conversationId, proposal).get("type").asString()).isEqualTo("expired");
	}

	@Test
	void aProposalOfAForgottenConversationHasExpired() {
		var session = login(users.create(Role.USER));
		var reference = raiseTicket(session, "Export to PDF fails");
		var conversationId = UUID.randomUUID();
		var proposal = proposeClose(session, conversationId, reference, null);
		forget(session, conversationId);

		var outcome = confirm(session, conversationId, proposal);

		assertThat(outcome.get("type").asString()).isEqualTo("expired");
		assertThat(status(session, reference)).isEqualTo("NEW");
	}

	/// The session's user decides whose conversation a confirmation reaches, never the ids in the path alone.
	@Test
	void anotherUsersProposalHasExpiredForTheCaller() {
		var author = login(users.create(Role.USER));
		var support = login(users.create(Role.SUPPORT));
		var reference = raiseTicket(author, "Export to PDF fails");
		var conversationId = UUID.randomUUID();
		var proposal = proposeClose(author, conversationId, reference, null);

		var outcome = confirm(support, conversationId, proposal);

		assertThat(outcome.get("type").asString()).isEqualTo("expired");
		assertThat(status(author, reference)).isEqualTo("NEW");
	}

	/// A decided outcome lasts as long as its conversation, which ends once nobody uses it.
	@Test
	void aDecidedProposalOfAConversationIdlePastTheTimeoutHasExpired() {
		var session = login(users.create(Role.USER));
		var reference = raiseTicket(session, "Export to PDF fails");
		var conversationId = UUID.randomUUID();
		var proposal = proposeClose(session, conversationId, reference, null);
		confirm(session, conversationId, proposal);

		chat.forgetIdle(clock.instant().plus(idleTimeout));
		var outcome = confirm(session, conversationId, proposal);

		assertThat(outcome.get("type").asString()).isEqualTo("expired");
		assertThat(status(session, reference)).isEqualTo("CLOSED");
	}

	/// Deciding a card is using the conversation: the note the decision leaves is for the next turn.
	@Test
	void aDecisionKeepsItsConversationFromIdling() {
		var session = login(users.create(Role.USER));
		var reference = raiseTicket(session, "Export to PDF fails");
		var conversationId = UUID.randomUUID();
		var asked = clock.instant();
		var proposal = proposeClose(session, conversationId, reference, null);
		clock.shift(Duration.ofMinutes(10));
		confirm(session, conversationId, proposal);

		chat.forgetIdle(asked.plus(idleTimeout).plus(Duration.ofMinutes(1)));
		model.script(answer("It is closed."));
		ask(session, conversationId, "Is it closed?");

		assertThat(userMessages(model.prompts().getFirst()))
				.contains("<note>The user confirmed: " + reference + " was closed.</note>");
	}

	/// The card arrives while the answer still streams, and the user may confirm before it ends: memory keeps the turn
	/// before the note about it, as the user saw them.
	@Test
	void aConfirmationWhileItsTurnStreamsIsNotedAfterThatTurn() throws Exception {
		var session = login(users.create(Role.USER));
		var reference = raiseTicket(session, "Export to PDF fails");
		var conversationId = UUID.randomUUID();
		var confirmed = new CountDownLatch(1);
		model.script(toolCall("closeTicket", "{\"reference\":\"" + reference + "\"}"),
				after(() -> await(confirmed), answer("Confirm the close on the card.")));

		try (var stream = new OpenStream(port, session, primeCsrf(), conversationId, "Close " + reference)) {
			var proposal = stream.nextData("confirmation");
			assertThat(confirm(session, conversationId, proposal).get("type").asString()).isEqualTo("done");
			confirmed.countDown();
			stream.nextData("done");
		}
		model.script(answer("It is closed."));
		ask(session, conversationId, "Is it closed?");

		var remembered = model.prompts().getFirst().getInstructions().stream()
				.filter(message -> !(message instanceof SystemMessage))
				.map(Message::getText)
				.toList();
		assertThat(remembered.subList(0, remembered.size() - 1)).containsExactly("Close " + reference,
				"Confirm the close on the card.", "<note>The user confirmed: " + reference + " was closed.</note>");
	}

	/// A conversation forgotten while a tool proposes keeps nothing: its proposal answers expired, as every proposal of
	/// a forgotten conversation does, and no note brings its memory back.
	@Test
	void aCloseProposedWhileItsConversationIsForgottenHasExpired() {
		var session = login(users.create(Role.USER));
		var reference = raiseTicket(session, "Export to PDF fails");
		var conversationId = UUID.randomUUID();
		model.script(after(() -> forget(session, conversationId),
				toolCall("closeTicket", "{\"reference\":\"" + reference + "\"}")), answer("Confirm it."));
		var proposal = confirmations(ask(session, conversationId, "Close " + reference)).getFirst();

		var outcome = confirm(session, conversationId, proposal);

		assertThat(outcome.get("type").asString()).isEqualTo("expired");
		assertThat(status(session, reference)).isEqualTo("NEW");
		model.script(answer("Hello."));
		ask(session, conversationId, "Hello");
		assertThat(model.prompts().getFirst().getInstructions()).filteredOn(UserMessage.class::isInstance)
				.hasSize(1);
	}

	@Test
	void aConfirmedRaiseRaisesOneUntriagedTicketInTheCustomersOrganization() {
		var customer = users.create(Role.USER);
		var session = login(customer);
		var conversationId = UUID.randomUUID();

		var proposal = proposeRaise(session, conversationId, Map.of("title", "Export to PDF fails",
				"description", "The export stops at 90% with no error."));

		assertThat(proposal.get("action").get("operation").asString()).isEqualTo("raise");
		assertThat(proposal.get("action").get("title").asString()).isEqualTo("Export to PDF fails");
		assertThat(proposal.get("action").get("description").asString())
				.isEqualTo("The export stops at 90% with no error.");
		assertThat(proposal.get("action").get("category").isNull()).isTrue();

		var outcome = confirm(session, conversationId, proposal);

		assertThat(outcome.get("type").asString()).isEqualTo("done");
		var ticket = ticket(session, outcome.get("reference").asString());
		assertThat(ticket.get("summary").get("title").asString()).isEqualTo("Export to PDF fails");
		assertThat(ticket.get("description").asString()).isEqualTo("The export stops at 90% with no error.");
		assertThat(ticket.get("summary").get("category").isNull()).isTrue();
		assertThat(ticket.get("summary").get("author").get("id").asString()).isEqualTo(customer.id().toString());
		assertThat(ticket.get("summary").get("organization").get("id").asString())
				.isEqualTo(organizationOf(customer).toString());
	}

	@Test
	void aRaiseWithTheCategoryTheUserNamedRaisesATicketOfThatCategory() {
		var session = login(users.create(Role.USER));
		var conversationId = UUID.randomUUID();
		var proposal = proposeRaise(session, conversationId, Map.of("title", "Export to Excel",
				"description", "Please add an Excel export next to the PDF one.", "category", "FEATURE_REQUEST"));

		assertThat(proposal.get("action").get("category").asString()).isEqualTo("FEATURE_REQUEST");
		var outcome = confirm(session, conversationId, proposal);

		var ticket = ticket(session, outcome.get("reference").asString());
		assertThat(ticket.get("summary").get("category").asString()).isEqualTo("FEATURE_REQUEST");
	}

	@Test
	void theRaisesOfOneTurnAreEachConfirmable() {
		var session = login(users.create(Role.USER));
		var conversationId = UUID.randomUUID();
		model.script(toolCall("raiseTicket", "{\"title\":\"Login fails\",\"description\":\"The login page hangs.\"}"),
				toolCall("raiseTicket", "{\"title\":\"Wrong invoice\",\"description\":\"It is doubled.\"}"),
				answer("Confirm both on the cards."));

		var proposals = confirmations(ask(session, conversationId, "Raise one about the login, one about the invoice"));

		assertThat(proposals).hasSize(2);
		assertThat(proposals).allSatisfy(proposal -> assertThat(proposal.get("supersedes").size()).isZero());
		var titles = new ArrayList<String>();
		for (var proposal : proposals) {
			var outcome = confirm(session, conversationId, proposal);
			assertThat(outcome.get("type").asString()).isEqualTo("done");
			titles.add(ticket(session, outcome.get("reference").asString()).get("summary").get("title").asString());
		}
		assertThat(titles).containsExactly("Login fails", "Wrong invoice");
	}

	@Test
	void aConfirmedCommentIsAddedAsTheCustomer() {
		var customer = users.create(Role.USER);
		var session = login(customer);
		var reference = raiseTicket(session, "Export to PDF fails");
		var conversationId = UUID.randomUUID();

		var proposal = proposeComment(session, conversationId,
				Map.of("reference", reference, "body", "It also fails for Word."));

		assertThat(proposal.get("action").get("operation").asString()).isEqualTo("comment");
		assertThat(proposal.get("action").get("reference").asString()).isEqualTo(reference);
		assertThat(proposal.get("action").get("body").asString()).isEqualTo("It also fails for Word.");
		assertThat(proposal.get("action").get("internal").asBoolean()).isFalse();
		assertThat(ticket(session, reference).get("comments").size()).isZero();

		var outcome = confirm(session, conversationId, proposal);

		assertThat(outcome.get("type").asString()).isEqualTo("done");
		assertThat(outcome.get("reference").asString()).isEqualTo(reference);
		assertThat(ticket(session, reference).get("comments").valueStream()
				.map(comment -> comment.get("body").asString() + " by " + comment.get("author").get("id").asString()))
				.containsExactly("It also fails for Word. by " + customer.id());
	}

	/// The card says who reads a public comment from the ticket the tool read, as the comment form does.
	@Test
	void aProposedCommentCarriesTheTicketsTitleStatusAndOrganizationAsRead() {
		var customer = login(users.create(Role.USER));
		var support = login(users.create(Role.SUPPORT));
		var reference = raiseTicket(customer, "Export to PDF fails");
		var organization = ticket(customer, reference).get("summary").get("organization").get("name").asString();

		var action = proposeComment(support, UUID.randomUUID(),
				Map.of("reference", reference, "body", "Could you send the exported file?", "internal", false))
				.get("action");

		assertThat(action.get("title").asString()).isEqualTo("Export to PDF fails");
		assertThat(action.get("status").asString()).isEqualTo("NEW");
		assertThat(action.get("organization").asString()).isEqualTo(organization).startsWith("Test Organization");
	}

	@Test
	void supportStaffsConfirmedInternalNoteIsReadBySupportStaffAndNotByTheCustomer() {
		var customer = login(users.create(Role.USER));
		var support = login(users.create(Role.SUPPORT));
		var reference = raiseTicket(customer, "Export to PDF fails");
		var conversationId = UUID.randomUUID();

		var proposal = proposeComment(support, conversationId,
				Map.of("reference", reference, "body", "Likely the font cache again.", "internal", true));

		assertThat(proposal.get("action").get("internal").asBoolean()).isTrue();
		assertThat(confirm(support, conversationId, proposal).get("type").asString()).isEqualTo("done");
		assertThat(ticket(support, reference).get("comments").valueStream()
				.map(comment -> comment.get("body").asString()
						+ (comment.get("internal").asBoolean() ? " (internal)" : "")))
				.containsExactly("Likely the font cache again. (internal)");
		assertThat(ticket(customer, reference).get("comments").size()).isZero();
	}

	/// Support staff's public reply moves a new ticket on as through the REST API (ADR 0004).
	@Test
	void supportStaffsConfirmedPublicCommentIsTheFirstResponseAndPutsANewTicketInProgress() {
		var customer = login(users.create(Role.USER));
		var support = login(users.create(Role.SUPPORT));
		var reference = raiseTicket(customer, "Export to PDF fails");
		var conversationId = UUID.randomUUID();
		var proposal = proposeComment(support, conversationId,
				Map.of("reference", reference, "body", "Could you send the exported file?", "internal", false));

		assertThat(confirm(support, conversationId, proposal).get("type").asString()).isEqualTo("done");

		var ticket = ticket(customer, reference);
		assertThat(ticket.get("comments").valueStream().map(comment -> comment.get("body").asString()))
				.containsExactly("Could you send the exported file?");
		assertThat(ticket.get("summary").get("status").asString()).isEqualTo("IN_PROGRESS");
		assertThat(ticket.get("summary").get("firstResponseAt").isNull()).isFalse();
	}

	private List<String> commentBodies(String session, String reference) {
		return ticket(session, reference).get("comments").valueStream().map(comment -> comment.get("body").asString())
				.toList();
	}

	/// Asks to comment with the model calling `addComment` with `arguments`, and returns the `confirmation` event's
	/// data.
	private JsonNode proposeComment(String session, UUID conversationId, Map<String, Object> arguments) {
		model.script(toolCall("addComment", JSON.writeValueAsString(arguments)),
				answer("Confirm the comment on the card."));
		var reply = ask(session, conversationId, "Comment on " + arguments.get("reference"));
		assertThat(reply.names()).last().isEqualTo("done");
		var confirmations = confirmations(reply);
		assertThat(confirmations).hasSize(1);
		return confirmations.getFirst();
	}

	/// Asks to raise a ticket with the model calling `raiseTicket` with `arguments`, and returns the `confirmation`
	/// event's data.
	private JsonNode proposeRaise(String session, UUID conversationId, Map<String, String> arguments) {
		model.script(toolCall("raiseTicket", JSON.writeValueAsString(arguments)),
				answer("Confirm the new ticket on the card."));
		var reply = ask(session, conversationId, "Raise a ticket: " + arguments.get("title"));
		assertThat(reply.names()).last().isEqualTo("done");
		var confirmations = confirmations(reply);
		assertThat(confirmations).hasSize(1);
		return confirmations.getFirst();
	}

	private UUID organizationOf(TestUser customer) {
		return jdbc.sql("SELECT organization_id FROM app_user WHERE id = :id").param("id", customer.id())
				.query(UUID.class)
				.single();
	}

	/// Asks to close `reference` with the model calling `closeTicket`, and returns the `confirmation` event's data.
	private JsonNode proposeClose(String session, UUID conversationId, String reference, @Nullable String resolution) {
		var arguments = new LinkedHashMap<String, String>();
		arguments.put("reference", reference);
		if (resolution != null) {
			arguments.put("resolution", resolution);
		}
		model.script(toolCall("closeTicket", JSON.writeValueAsString(arguments)),
				answer("Confirm the close on the card."));
		var reply = ask(session, conversationId, "Close " + reference);
		assertThat(reply.names()).last().isEqualTo("done");
		var confirmations = confirmations(reply);
		assertThat(confirmations).hasSize(1);
		return confirmations.getFirst();
	}

	private static void await(CountDownLatch latch) {
		try {
			assertThat(latch.await(10, TimeUnit.SECONDS)).as("the test confirmed in time").isTrue();
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(ex);
		}
	}

	private static List<String> userMessages(Prompt prompt) {
		return prompt.getInstructions().stream().filter(UserMessage.class::isInstance).map(Message::getText).toList();
	}

	/// Edits the ticket's fields as support staff signed in with `session`, at its current version.
	private void edit(String session, String reference, Map<String, String> changes) {
		var version = ticket(session, reference).get("version").asLong();
		var csrf = primeCsrf();
		var response = http().patch().uri("/api/tickets/{reference}", reference)
				.header("X-XSRF-TOKEN", csrf.header())
				.header(HttpHeaders.COOKIE, csrf.cookie() + "; SESSION=" + session)
				.header(HttpHeaders.IF_MATCH, "\"" + version + "\"")
				.contentType(MediaType.APPLICATION_JSON)
				.body(changes)
				.retrieve()
				.toBodilessEntity();
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
	}

	private String status(String session, String reference) {
		return ticket(session, reference).get("summary").get("status").asString();
	}


	/// The changes after the ticket was raised.
	private static List<JsonNode> changes(JsonNode ticket) {
		return ticket.get("history").valueStream().filter(entry -> !entry.get("field").asString().equals("CREATED"))
				.toList();
	}

}
