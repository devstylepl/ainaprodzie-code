package app.retrofit.chat;

import static app.retrofit.chat.ScriptedChatModel.answer;
import static app.retrofit.chat.ScriptedChatModel.toolCall;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import app.retrofit.TestOrganizations;
import app.retrofit.auth.Role;
import app.retrofit.knowledge.TestKnowledge;
import app.retrofit.knowledge.Visibility;
import tools.jackson.databind.JsonNode;

/// `searchKnowledge` and the `sources` event: the chunks a search found for the caller's audience reach the user
/// beside the answer as the tool returned them, while the model reads them numbered and pseudonymized (knowledge ADR
/// 0005).
class ChatSourcesEventTests extends ChatServerContext {

	private static final String QUERY = "change the plan";

	@Autowired
	TestKnowledge knowledge;

	@Autowired
	ChatSettingStore settings;

	@BeforeEach
	void protectPersonalDataInTheApp() {
		settings.change(new ChatSettingsChange(false, false, true, true, "chat-gemini", null, null, null));
	}

	@AfterEach
	void removeTheChunks() {
		knowledge.clear();
	}

	@Test
	void aSearchThatFoundChunksSendsThemAsSourcesAndTheModelReadsThemNumbered() {
		var session = login(users.create(Role.USER));
		knowledge.query(QUERY);
		var chunkId = knowledge.article("billing-" + suffix(), new Visibility.Public(), "Billing and plans",
				"Changing the plan", "Owners change the plan under Settings > Billing.", 0);
		model.script(toolCall("searchKnowledge", "{\"query\":\"" + QUERY + "\"}"),
				answer("Owners change it under Settings > Billing [1]."));

		var reply = ask(session, "How do I change the plan?");

		assertThat(reply.names()).startsWith("tool", "sources").endsWith("done").containsOnlyOnce("sources");
		var event = sources(reply);
		assertThat(event.get("toolCall").asInt()).isZero();
		assertThat(event.get("firstNumber").asInt()).isEqualTo(1);
		var source = event.get("sources").get(0);
		assertThat(source.get("chunkId").asString()).isEqualTo(chunkId.toString());
		assertThat(source.get("kind").asString()).isEqualTo("ARTICLE");
		assertThat(source.get("title").asString()).isEqualTo("Billing and plans");
		assertThat(source.get("headings").toString()).isEqualTo("[\"Changing the plan\"]");
		var read = JSON.readTree(model.toolResults().getFirst()).get("sources").get(0);
		assertThat(read.get("number").asInt()).isEqualTo(1);
		assertThat(read.get("title").asString()).isEqualTo("Billing and plans");
		assertThat(read.get("section").asString()).isEqualTo("Changing the plan");
		assertThat(read.get("collection").asString()).isEqualTo("FAQ");
		assertThat(read.get("updated").asString()).isEqualTo(TestKnowledge.UPDATED_ON.toString());
		assertThat(read.get("text").asString()).isEqualTo("Owners change the plan under Settings > Billing.");
	}

	@Test
	void aSearchThatFoundNothingSendsNoSourcesAndTellsTheModelSo() {
		var session = login(users.create(Role.USER));
		knowledge.query(QUERY);
		knowledge.article("far-" + suffix(), new Visibility.Public(), "Notifications", null, "Email digests.", 10);
		model.script(toolCall("searchKnowledge", "{\"query\":\"" + QUERY + "\"}"), answer("I do not know."));

		var reply = ask(session, "How do I change the plan?");

		assertThat(reply.names()).startsWith("tool", "token").endsWith("done").doesNotContain("sources");
		assertThat(JSON.readTree(model.toolResults().getFirst()).get("message").asString())
				.isEqualTo(KnowledgeTools.NOTHING_FOUND);
	}

	/// The other organization's and the internal chunk are nearest to the query, and still never reach a customer:
	/// neither in the sources nor in what the model reads.
	@Test
	void aCustomersSearchNeverCarriesAnotherOrganizationsOrAnInternalChunk() {
		var organizations = new TestOrganizations(jdbc);
		var own = organizations.createOrganization("Own-", 240);
		var other = organizations.createOrganization("Other-", 240);
		var customer = users.create(Role.USER);
		organizations.moveCustomer(customer.id(), own);
		knowledge.query(QUERY);
		knowledge.ticket("RET-" + (900_000_000 + System.nanoTime() % 1000), other, "Other's plan", "Other's secret.", "Done.", 0);
		knowledge.article("internal-" + suffix(), new Visibility.Internal(), "Escalation", null, "Internal rule.", 0);
		var ownChunk = knowledge.article("own-" + suffix(), new Visibility.Organization(own), "Own SLA", null,
				"Own terms.", 0.1f);
		var publicChunk = knowledge.article("public-" + suffix(), new Visibility.Public(), "Billing", null,
				"Public text.", 0.2f);
		model.script(toolCall("searchKnowledge", "{\"query\":\"" + QUERY + "\"}"), answer("See [1] and [2]."));

		var reply = ask(login(customer), "How do I change the plan?");

		assertThat(sources(reply).get("sources").valueStream().map(source -> source.get("chunkId").asString()))
				.containsExactly(ownChunk.toString(), publicChunk.toString());
		assertThat(model.toolResults().getFirst()).contains("Own terms.", "Public text.")
				.doesNotContain("Other's", "Internal rule.");
	}

	@Test
	void theSourcesHoldTheRealNamesWhileTheModelReadsPlaceholders() {
		var name = "Una Lind";
		var session = login(users.create(Role.USER));
		knowledge.query(QUERY);
		knowledge.article("contact-" + suffix(), new Visibility.Public(), "Account manager", null,
				"Ask " + name + " to change the plan.", 0);
		users.create(Role.SUPPORT, name);
		model.script(toolCall("searchKnowledge", "{\"query\":\"" + QUERY + "\"}"), answer("Ask <PERSON_1> [1]."));

		var reply = ask(session, "How do I change the plan?");

		assertThat(sources(reply).get("sources").get(0).get("text").asString()).contains(name);
		assertThat(model.toolResults().getFirst()).contains("<PERSON_1>").doesNotContain(name);
		assertThat(reply.text()).contains(name);
	}

	/// Two searches in one turn: the second's sources are numbered after the first's, so a citation names one
	/// source, and a ticket's source names its reference.
	@Test
	void theSourcesAreNumberedThroughTheTurnAndATicketSourceNamesItsReference() {
		var organizations = new TestOrganizations(jdbc);
		var organization = organizations.createOrganization("Own-", 240);
		var support = users.create(Role.SUPPORT);
		var reference = "RET-" + (900_000_000 + System.nanoTime() % 1000);
		knowledge.query(QUERY);
		knowledge.query("export to Excel");
		knowledge.article("billing-" + suffix(), new Visibility.Public(), "Billing", "Plans", "Plans text.", 0);
		knowledge.article("faq-" + suffix(), new Visibility.Public(), "FAQ", null, "FAQ text.", 0.1f);
		knowledge.ticket(reference, organization, "Excel export", "Use CSV.", "Done.", 0.2f);
		model.script(toolCall("searchKnowledge", "{\"query\":\"" + QUERY + "\"}"),
				toolCall("searchKnowledge", "{\"query\":\"export to Excel\"}"), answer("See [1] and [4]."));

		var reply = ask(login(support), "How do I change the plan and export to Excel?");

		var events = reply.events("sources");
		assertThat(events).hasSize(2);
		assertThat(events.get(0).data().get("toolCall").asInt()).isZero();
		assertThat(events.get(0).data().get("firstNumber").asInt()).isEqualTo(1);
		assertThat(events.get(1).data().get("toolCall").asInt()).isEqualTo(1);
		assertThat(events.get(1).data().get("firstNumber").asInt()).isEqualTo(4);
		var ticket = events.get(1).data().get("sources").get(2);
		assertThat(ticket.get("kind").asString()).isEqualTo("TICKET");
		assertThat(ticket.get("sourceId").asString()).isEqualTo(reference);
		assertThat(ticket.get("text").asString()).isEqualTo("Use CSV.");
		assertThat(ticket.get("resolution").asString()).isEqualTo("Done.");
		var read = JSON.readTree(model.toolResults().getLast()).get("sources").get(2);
		assertThat(read.get("number").asInt()).isEqualTo(6);
		assertThat(read.get("ticket").asString()).isEqualTo(reference);
		assertThat(read.has("collection")).isFalse();
		assertThat(read.get("text").asString()).isEqualTo("Use CSV.\n\nResolution: Done.");
	}

	@Test
	void anUnavailableSearchTellsTheModelSoAndSendsNoSources() {
		var session = login(users.create(Role.USER));
		knowledge.unavailable(true);
		model.script(toolCall("searchKnowledge", "{\"query\":\"" + QUERY + "\"}"), answer("Try again later."));

		var reply = ask(session, "How do I change the plan?");

		assertThat(reply.names()).doesNotContain("sources").endsWith("done");
		assertThat(model.toolResults()).containsExactly("Could not search the knowledge base right now. Tell the "
				+ "user so: do not answer from what you know yourself, and do not say that the knowledge base has no "
				+ "answer.");
	}

	/// A blank query never reaches the search, which would refuse it as unavailable: the model is asked to search
	/// again in words rather than told that the knowledge base is down.
	@Test
	void aBlankQueryIsNotSearchedAndTheModelIsAskedToSearchInWords() {
		var session = login(users.create(Role.USER));
		knowledge.unavailable(true);
		model.script(toolCall("searchKnowledge", "{\"query\":\"  \"}"), answer("Could you say more?"));

		var reply = ask(session, "How do I change the plan?");

		assertThat(reply.names()).doesNotContain("sources").endsWith("done");
		assertThat(JSON.readTree(model.toolResults().getFirst()).get("message").asString())
				.isEqualTo(KnowledgeTools.BLANK_QUERY);
	}

	private String suffix() {
		return getClass().getSimpleName() + "-" + System.nanoTime();
	}

	private static JsonNode sources(Reply reply) {
		return reply.events("sources").getFirst().data();
	}

}
