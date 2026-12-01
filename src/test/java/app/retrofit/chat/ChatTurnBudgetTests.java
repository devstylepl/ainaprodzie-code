package app.retrofit.chat;

import static app.retrofit.chat.StubModelServer.answerStream;
import static app.retrofit.chat.StubModelServer.toolCallStream;
import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.awaitility.Awaitility.await;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;

import app.retrofit.RandomPortContext;
import app.retrofit.TestUsers;
import app.retrofit.auth.Role;
import app.retrofit.chat.ChatServerContext.Reply;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;

/// A turn stops once its model calls have spent the turn budget (chat ADR 0023), 0.01 US dollars under the `test`
/// profile. The real OpenAI client reads the calls from [StubModelServer], which streams a call's usage, with LiteLLM's
/// `cost`, in a chunk of its own after the chunk that completes the call: a check that decided at the tool call would
/// not have the call's cost yet.
@TestPropertySource(properties = "spring.ai.model.chat=openai")
@Import(StubModelServer.Wiring.class)
class ChatTurnBudgetTests extends RandomPortContext {

	private static final String NO_COST = "{\"prompt_tokens\":10,\"completion_tokens\":2,\"total_tokens\":12}";

	@Autowired
	StubModelServer modelServer;

	@Autowired
	PasswordEncoder passwordEncoder;

	@Autowired
	InMemorySpanExporter exported;

	@Autowired
	SdkTracerProvider tracerProvider;

	@Autowired
	ChatSettingStore settings;

	private String session;

	@BeforeEach
	void signInAndForgetEarlierSpans() {
		var user = new TestUsers(jdbc, passwordEncoder).create(Role.USER);
		session = login(user.email(), user.password());
		settings.change(new ChatSettingsChange(true, false, true, true, "chat-gemini", null, null, null));
		tracerProvider.forceFlush().join(5, TimeUnit.SECONDS);
		exported.reset();
	}

	@Test
	void aCallThatAsksForAToolAfterTheTurnSpentItsBudgetEndsTheTurnBeforeTheToolRuns() {
		var conversationId = UUID.randomUUID();
		modelServer.script(toolCallStream("searchTickets", costing("0.006")),
				toolCallStream("searchTickets", costing("0.006")),
				answerStream("You have no tickets.", NO_COST));

		var stopped = ask(conversationId, "Which tickets mention the turn budget?");

		assertThat(stopped.names()).as("the tool call that ran, then the stopped model call's without its tool event")
				.containsExactly("toolStarted", "tool", "toolStarted", "error");
		assertThat(stopped.events("error").getFirst().data().get("code").asString())
				.isEqualTo("turn-budget-exceeded");
		assertThat(modelServer.requests()).as("the model calls: a third one would carry the result of a tool that ran")
				.hasSize(2);

		modelServer.script(answerStream("Hello.", NO_COST));
		ask(conversationId, "Hello");

		assertThat(modelServer.requests().getFirst().body()).as("what memory sends with the next question")
				.doesNotContain("turn budget");
	}

	@Test
	void anAnswerWhoseCallTakesTheTurnOverItsBudgetReachesTheUserWhole() {
		modelServer.script(toolCallStream("searchTickets", costing("0.006")),
				answerStream("You have no tickets.", costing("0.5")));

		var reply = ask(UUID.randomUUID(), "Which tickets do I have?");

		assertThat(reply.names()).last().isEqualTo("done");
		assertThat(reply.text()).isEqualTo("You have no tickets.");
	}

	@Test
	void aTurnWhoseCallsReportNoCostNeverStopsOnTheBudget() {
		modelServer.script(toolCallStream("searchTickets", NO_COST), toolCallStream("searchTickets", NO_COST),
				toolCallStream("searchTickets", NO_COST), answerStream("You have no tickets.", NO_COST));

		var reply = ask(UUID.randomUUID(), "Which tickets do I have?");

		assertThat(reply.names()).last().isEqualTo("done");
		assertThat(reply.events("tool")).hasSize(3);
	}

	@Test
	void everyTurnsSpanCarriesTheTurnsCostAndTheBudget() {
		modelServer.script(toolCallStream("searchTickets", costing("0.004")),
				answerStream("You have no tickets.", costing("0.0025")));

		var reply = ask(UUID.randomUUID(), "Which tickets do I have?");

		assertThat(reply.names()).last().isEqualTo("done");
		var turn = turnSpan();
		assertThat(turn.getAttributes().get(stringKey("retrofit.chat.turn.cost"))).isEqualTo("0.0065");
		assertThat(turn.getAttributes().get(stringKey("retrofit.chat.turn.budget"))).isEqualTo("0.01");
		assertThat(turn.getAttributes().get(stringKey("error.type"))).isNull();
	}

	/// LiteLLM computes a cost in binary floating point and writes it so; these two are a turn of the running app.
	@Test
	void aCostLiteLlmWritesWithFloatingPointNoiseCountsAsItsDecimalValue() {
		modelServer.script(toolCallStream("searchTickets", costing("0.0010869")),
				answerStream("You have no tickets.", costing("0.0016867999999999998")));

		ask(UUID.randomUUID(), "Which tickets do I have?");

		assertThat(turnSpan().getAttributes().get(stringKey("retrofit.chat.turn.cost"))).isEqualTo("0.0027737");
	}

	@Test
	void aStoppedTurnsSpanCarriesTheCodeAsItsErrorType() {
		modelServer.script(toolCallStream("searchTickets", costing("0.02")),
				answerStream("You have no tickets.", NO_COST));

		var reply = ask(UUID.randomUUID(), "Which tickets do I have?");

		assertThat(reply.names()).last().isEqualTo("error");
		var turn = turnSpan();
		assertThat(turn.getAttributes().get(stringKey("retrofit.chat.turn.cost"))).isEqualTo("0.02");
		assertThat(turn.getAttributes().get(stringKey("retrofit.chat.turn.budget"))).isEqualTo("0.01");
		assertThat(turn.getAttributes().get(stringKey("error.type"))).isEqualTo("turn-budget-exceeded");
	}

	@Test
	void aBudgetOfZeroIsRefused() {
		assertThatIllegalArgumentException().isThrownBy(() -> ChatService.checkBudget(BigDecimal.ZERO))
				.withMessageContaining("retrofit.chat.turn-budget");
	}

	/// The ChatClient span of the one question asked since the spans were forgotten, once exported.
	private SpanData turnSpan() {
		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
			tracerProvider.forceFlush().join(5, TimeUnit.SECONDS);
			assertThat(turnSpans()).hasSize(1);
		});
		return turnSpans().getFirst();
	}

	private List<SpanData> turnSpans() {
		return exported.getFinishedSpanItems().stream()
				.filter(span -> "chat_client".equals(span.getAttributes().get(stringKey("spring.ai.kind"))))
				.toList();
	}

	private static String costing(String dollars) {
		return "{\"prompt_tokens\":10,\"completion_tokens\":2,\"total_tokens\":12,\"cost\":" + dollars + "}";
	}

	private Reply ask(UUID conversationId, String text) {
		var csrf = primeCsrf();
		var response = http().post().uri("/api/chat/conversations/{conversationId}/messages", conversationId)
				.header("X-XSRF-TOKEN", csrf.header())
				.header(HttpHeaders.COOKIE, csrf.cookie() + "; SESSION=" + session)
				.contentType(MediaType.APPLICATION_JSON)
				.body(Map.of("text", text))
				.retrieve()
				.toEntity(String.class);
		return new Reply(response.getStatusCode(), response.getHeaders().getContentType(),
				response.getBody() == null ? "" : response.getBody());
	}

}
