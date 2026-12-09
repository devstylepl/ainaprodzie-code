package app.retrofit.chat;

import static app.retrofit.chat.ScriptedChatModel.answer;
import static app.retrofit.chat.ScriptedChatModel.toolCall;
import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;

import app.retrofit.auth.Role;
import app.retrofit.knowledge.TestKnowledge;
import app.retrofit.knowledge.Visibility;
import app.retrofit.personaldata.StubPersonalDataMasker;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import tools.jackson.databind.JsonNode;

/// The trace of a question as it leaves the app (chat ADR 0007): one trace with the HTTP request at its root, a span for
/// each model call and each tool call carrying the prompt's version and the texts, and nothing of other requests.
class ChatTracingTests extends ChatServerContext {

	private static final String QUESTION = "Which of our tickets are new?";

	private static final String ANSWER = "You have no new tickets.";

	private static final String QUESTION_URI = "/api/chat/conversations/{conversationId}/messages";

	@Autowired
	InMemorySpanExporter exported;

	@Autowired
	SdkTracerProvider tracerProvider;

	@Autowired
	StubPersonalDataMasker masker;

	@Autowired
	PromptVariants variants;

	@Autowired
	TestKnowledge knowledge;

	@Autowired
	ChatSettingStore settings;

	@BeforeEach
	void forgetEarlierSpans() {
		settings.change(new ChatSettingsChange(true, false, true, true, "chat-gemini", null, null, null));
		tracerProvider.forceFlush().join(5, TimeUnit.SECONDS);
		exported.reset();
	}

	@AfterEach
	void restoreTheMasker() {
		masker.reset();
		knowledge.clear();
	}

	@Test
	void aQuestionWithOneToolCallIsOneTraceWhoseModelAndToolCallSpansCarryThePromptVersionAndTheTexts() {
		var customer = users.create(Role.USER);
		var session = login(customer);
		var conversationId = UUID.randomUUID();
		model.script(toolCall("searchTickets", "{\"statuses\":[\"NEW\"]}"), answer(ANSWER));

		var reply = ask(session, conversationId, QUESTION);

		assertThat(reply.names()).last().isEqualTo("done");
		var spans = questionTrace();
		var modelCalls = spans.stream().filter(span -> "chat".equals(operation(span))).toList();
		var toolCalls = spans.stream().filter(span -> "execute_tool".equals(operation(span))).toList();
		assertThat(modelCalls).hasSize(2);
		assertThat(toolCalls).hasSize(1);
		assertThat(spans).extracting(SpanData::getTraceId).containsOnly(httpRequest(spans).getTraceId());
		assertThat(httpRequest(spans).getResource().getAttribute(stringKey("openinference.project.name")))
				.isEqualTo("retrofit");
		assertThat(spans).allSatisfy(span -> assertThat(span == httpRequest(spans)
				|| span.getAttributes().get(stringKey("spring.ai.kind")) != null
				|| operation(span) != null).as("%s is the request or a Spring AI span", span.getName()).isTrue());
		assertThat(text(httpRequest(spans), "openinference.span.kind")).isEqualTo("CHAIN");
		assertThat(modelCalls).allSatisfy(span -> assertThat(text(span, "openinference.span.kind")).isEqualTo("LLM"));
		assertThat(toolCalls).allSatisfy(span -> assertThat(text(span, "openinference.span.kind")).isEqualTo("TOOL"));
		for (var span : concat(modelCalls, toolCalls)) {
			assertThat(text(span, "retrofit.prompt.name")).isEqualTo("chat-system-customer");
			assertThat(text(span, "retrofit.prompt.version")).isEqualTo(customersPrompt().version()).hasSize(12);
			assertThat(text(span, "session.id")).isEqualTo(conversationId.toString());
			assertThat(text(span, "user.id")).isEqualTo(customer.id().toString());
		}

		var toolCallRequest = modelCalls.stream().filter(span -> text(span, "gen_ai.output.messages")
				.contains("tool_call")).findFirst().orElseThrow();
		var input = json(toolCallRequest, "gen_ai.input.messages");
		assertThat(input.get(0).get("role").asString()).isEqualTo("system");
		assertThat(input.get(0).get("parts").get(0).get("content").asString()).isEqualTo(customersPrompt().text());
		assertThat(input.get(1).get("role").asString()).isEqualTo("user");
		assertThat(input.get(1).get("parts").get(0).get("content").asString()).endsWith(QUESTION);
		var toolCallPart = json(toolCallRequest, "gen_ai.output.messages").get(0).get("parts").get(0);
		assertThat(toolCallPart.get("type").asString()).isEqualTo("tool_call");
		assertThat(toolCallPart.get("name").asString()).isEqualTo("searchTickets");
		assertThat(toolCallPart.get("arguments").get("statuses").get(0).asString()).isEqualTo("NEW");

		var answerCall = modelCalls.stream().filter(span -> span != toolCallRequest).findFirst().orElseThrow();
		var answerInput = json(answerCall, "gen_ai.input.messages");
		assertThat(answerInput.get(answerInput.size() - 1).get("role").asString()).isEqualTo("tool");
		assertThat(answerInput.get(answerInput.size() - 1).get("parts").get(0).get("type").asString())
				.isEqualTo("tool_call_response");
		var answerMessage = json(answerCall, "gen_ai.output.messages").get(0);
		assertThat(answerMessage.get("role").asString()).isEqualTo("assistant");
		assertThat(answerMessage.get("parts").get(0).get("content").asString()).isEqualTo(ANSWER);
		assertThat(answerMessage.has("finish_reason")).isTrue();

		var toolCall = toolCalls.getFirst();
		assertThat(text(toolCall, "gen_ai.tool.name")).isEqualTo("searchTickets");
		assertThat(text(toolCall, "gen_ai.tool.call.arguments")).isEqualTo("{\"statuses\":[\"NEW\"]}");
		assertThat(JSON.readTree(text(toolCall, "gen_ai.tool.call.result")).has("tickets")).isTrue();
	}

	/// The user's words travel in the question, the model's tool arguments, the tool's result and the answer: whatever
	/// attribute carries them out of the app went through the masker.
	@Test
	void everyTextOfAQuestionLeavesTheAppOnlyMasked() {
		var personalData = "Kowalski";
		var session = login(users.create(Role.USER));
		masker.masking(personalData);
		model.script(toolCall("getTicket", "{\"reference\":\"" + personalData + "\"}"),
				answer("There is no ticket " + personalData + "."));

		var reply = ask(session, "What did " + personalData + " write?");

		assertThat(reply.names()).last().isEqualTo("done");
		var attributes = questionTrace().stream()
				.flatMap(span -> span.getAttributes().asMap().entrySet().stream()
						.map(attribute -> span.getName() + " " + attribute.getKey() + "=" + attribute.getValue()))
				.toList();
		assertThat(attributes).noneMatch(attribute -> attribute.contains(personalData));
		assertThat(attributes).filteredOn(attribute -> attribute.contains(StubPersonalDataMasker.MASKED))
				.hasSizeGreaterThanOrEqualTo(4);
	}

	/// A trace shows the model's proposal and the person's decision (chat ADR 0012): the confirmation request has a
	/// span of its own, whose arguments leave the app only masked.
	@Test
	void aConfirmationHasItsOwnSpanWithTheConversationTheOperationAndTheOutcome() {
		var personalData = "Kowalski";
		var session = login(users.create(Role.USER));
		var reference = raiseTicket(session, "Export to PDF fails");
		var conversationId = UUID.randomUUID();
		model.script(toolCall("closeTicket", "{\"reference\":\"" + reference + "\",\"resolution\":\"Fixed by "
				+ personalData + "\"}"), answer("Confirm it on the card."));
		var proposal = confirmations(ask(session, conversationId, "Close " + reference)).getFirst();
		masker.masking(personalData);
		forgetEarlierSpans();

		confirm(session, conversationId, proposal);

		var spans = trace("/api/chat/conversations/{conversationId}/proposals/{proposalId}/confirmation");
		var confirmation = spans.stream().filter(span -> span.getName().equals("chat confirmation")).findFirst()
				.orElseThrow();
		assertThat(text(confirmation, "session.id")).isEqualTo(conversationId.toString());
		assertThat(text(confirmation, "retrofit.chat.operation")).isEqualTo("close");
		assertThat(text(confirmation, "retrofit.chat.outcome")).isEqualTo("done");
		assertThat(text(confirmation, "retrofit.chat.proposal.arguments"))
				.contains(reference, StubPersonalDataMasker.MASKED)
				.doesNotContain(personalData);
		assertThat(spans).extracting(SpanData::getTraceId).containsOnly(confirmation.getTraceId());
	}

	/// The search of the knowledge base is OpenInference's RETRIEVER span under its tool call, with the query and each
	/// chunk's id, distance and text, the texts masked like every other (knowledge ADR 0005).
	@Test
	void aKnowledgeSearchIsARetrieverSpanUnderItsToolCallWithTheQueryAndTheChunksMasked() {
		var personalData = "Kowalski";
		var query = "plan of " + personalData;
		var session = login(users.create(Role.USER));
		// The knowledge base embeds the query as the masker leaves it.
		knowledge.query("plan of " + StubPersonalDataMasker.MASKED);
		var chunkId = knowledge.article("plans-" + UUID.randomUUID(), new Visibility.Public(), "Plans", "Owners",
				"Ask " + personalData + " to change the plan.", 0);
		masker.masking(personalData);
		model.script(toolCall("searchKnowledge", "{\"query\":\"" + query + "\"}"), answer("Ask the owner [1]."));

		var reply = ask(session, "Who changes the plan?");

		assertThat(reply.names()).last().isEqualTo("done");
		var spans = questionTrace();
		var toolCall = spans.stream().filter(span -> "execute_tool".equals(operation(span))).findFirst().orElseThrow();
		var retriever = spans.stream().filter(span -> "RETRIEVER".equals(text(span, "openinference.span.kind")))
				.findFirst().orElseThrow();
		assertThat(retriever.getParentSpanId()).isEqualTo(toolCall.getSpanId());
		assertThat(text(retriever, "input.value")).isEqualTo("plan of " + StubPersonalDataMasker.MASKED);
		assertThat(text(retriever, "retrieval.documents.0.document.id")).isEqualTo(chunkId.toString());
		assertThat(Double.parseDouble(text(retriever, "retrieval.documents.0.document.score"))).isBetween(0.0, 0.01);
		assertThat(text(retriever, "retrieval.documents.0.document.content"))
				.isEqualTo("Ask " + StubPersonalDataMasker.MASKED + " to change the plan.");
		assertThat(json(retriever, "retrieval.documents.0.document.metadata").get("title").asString())
				.isEqualTo("Plans");
		assertThat(text(retriever, "session.id")).isNotBlank();
	}

	@Test
	void aBlankKnowledgeQueryIsNoRetrieverSpan() {
		var session = login(users.create(Role.USER));
		model.script(toolCall("searchKnowledge", "{\"query\":\"\"}"), answer("Could you say more?"));

		var reply = ask(session, "Who changes the plan?");

		assertThat(reply.names()).last().isEqualTo("done");
		var spans = questionTrace();
		assertThat(spans).filteredOn(span -> "execute_tool".equals(operation(span))).hasSize(1);
		assertThat(spans).noneMatch(span -> "RETRIEVER".equals(text(span, "openinference.span.kind")));
	}

	/// Without Presidio in the app, its spans leave with the texts as they are, and a masker that would fail withholds
	/// nothing (chat ADR 0018).
	@Test
	void withoutPresidioInTheAppTheTextsLeaveUnmasked() {
		settings.change(new ChatSettingsChange(true, false, true, false, "chat-gemini", null, null, null));
		var personalData = "Kowalski";
		var session = login(users.create(Role.USER));
		masker.failing(true);
		model.script(toolCall("getTicket", "{\"reference\":\"" + personalData + "\"}"),
				answer("There is no ticket " + personalData + "."));

		var reply = ask(session, "What did " + personalData + " write?");

		assertThat(reply.names()).last().isEqualTo("done");
		var attributes = questionTrace().stream()
				.flatMap(span -> span.getAttributes().asMap().values().stream().map(String::valueOf))
				.toList();
		assertThat(attributes).anyMatch(attribute -> attribute.contains(personalData))
				.noneMatch(attribute -> attribute.contains(MaskingSpanExporter.WITHHELD));
	}

	@Test
	void aMaskerThatFailsWithholdsTheTextsAndTheAnswerStillEndsWithDone() {
		var session = login(users.create(Role.USER));
		masker.failing(true);
		model.script(toolCall("searchTickets", "{}"), answer(ANSWER));

		var reply = ask(session, QUESTION);

		assertThat(reply.names()).last().isEqualTo("done");
		assertThat(reply.text()).isEqualTo(ANSWER);
		var spans = questionTrace();
		var withTexts = spans.stream().filter(span -> operation(span) != null && span.getAttributes()
				.asMap().keySet().stream().anyMatch(TraceText::isText)).toList();
		assertThat(withTexts).hasSize(3);
		for (var span : withTexts) {
			for (var key : TraceText.KEYS) {
				var text = span.getAttributes().get(key);
				assertThat(text).as("%s on %s", key, span.getName()).isIn(null, MaskingSpanExporter.WITHHELD);
			}
			assertThat(text(span, "retrofit.prompt.version")).isEqualTo(customersPrompt().version());
		}
	}

	@Test
	void withTheSwitchOffAQuestionExportsNoSpan() {
		var session = login(users.create(Role.USER));
		settings.change(new ChatSettingsChange(false, false, true, true, "chat-gemini", null, null, null));
		model.script(toolCall("searchTickets", "{}"), answer(ANSWER));

		var reply = ask(session, QUESTION);

		assertThat(reply.names()).last().isEqualTo("done");
		await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(3)).untilAsserted(() -> {
			tracerProvider.forceFlush().join(5, TimeUnit.SECONDS);
			assertThat(exported.getFinishedSpanItems()).isEmpty();
		});
	}

	@Test
	void aRequestForTheChatSettingsIsNotTraced() {
		var session = login(users.create(Role.SUPPORT));
		var settingsRead = http().get().uri("/api/chat/settings")
				.header(HttpHeaders.COOKIE, "SESSION=" + session)
				.retrieve()
				.toBodilessEntity();
		assertThat(settingsRead.getStatusCode()).isEqualTo(HttpStatus.OK);
		model.script(answer(ANSWER));

		ask(session, QUESTION);

		assertThat(questionTrace()).noneSatisfy(span -> assertThat(text(span, "uri")).isEqualTo("/api/chat/settings"));
	}

	/// The spans exported since the test began, once the question's HTTP request is among them: the request span
	/// ends when the stream completes, which can be just after the client read its last event.
	private List<SpanData> questionTrace() {
		return trace(QUESTION_URI);
	}

	/// The spans exported once the request to `uri`, a path template, has ended.
	private List<SpanData> trace(String uri) {
		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
			tracerProvider.forceFlush().join(5, TimeUnit.SECONDS);
			assertThat(exported.getFinishedSpanItems())
					.anySatisfy(span -> assertThat(text(span, "uri")).isEqualTo(uri));
		});
		return exported.getFinishedSpanItems();
	}

	private static SpanData httpRequest(List<SpanData> spans) {
		return spans.stream().filter(ChatTracingTests::isChatRequest).findFirst().orElseThrow();
	}

	private static boolean isChatRequest(SpanData span) {
		return QUESTION_URI.equals(text(span, "uri"));
	}

	private static String operation(SpanData span) {
		return text(span, "gen_ai.operation.name");
	}

	private static String text(SpanData span, String key) {
		return span.getAttributes().get(stringKey(key));
	}

	private static JsonNode json(SpanData span, String key) {
		return JSON.readTree(text(span, key));
	}

	private static List<SpanData> concat(List<SpanData> first, List<SpanData> second) {
		return java.util.stream.Stream.concat(first.stream(), second.stream()).toList();
	}

	/// The questions here are a customer's with the chat's actions allowed.
	private SystemPrompt customersPrompt() {
		return variants.all().stream()
				.map(PromptVariant::prompt)
				.filter(prompt -> prompt.name().equals("chat-system-customer"))
				.findFirst()
				.orElseThrow();
	}

}
