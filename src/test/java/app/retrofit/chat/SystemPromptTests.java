package app.retrofit.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;

import app.retrofit.ticket.AuditedField;
import app.retrofit.ticket.LinkRelation;
import app.retrofit.ticket.TicketAction;
import app.retrofit.ticket.TicketCategory;
import app.retrofit.ticket.TicketPriority;
import app.retrofit.ticket.TicketStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/// The prompt names every code the tools return by the labels the SPA shows for it, so an answer reads "Czeka na
/// klienta" where the ticket's page does, never `WAITING_FOR_CUSTOMER`. A new code of these groups or a changed label
/// in the SPA's bundles fails here until the prompt follows: in the same pull request, or, for a change made on
/// `master`, in its forward merge into `lesson-1`.
class SystemPromptTests {

	/// The common part, which every prompt variant is built on (chat ADR 0024): the labels and the rules about the
	/// ticket's actions are there.
	private static final String COMMON = common();

	/// A line of the prompt's list of labels, such as `- LOW: Low | Niski`.
	private static final Pattern LABEL_LINE = Pattern.compile("- [A-Z_]+: .*");

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final JsonNode EN = bundle("en");

	private static final JsonNode PL = bundle("pl");

	/// A missing line leaves the model a code without a label. A label kept beside its renamed successor, or the line
	/// of a removed code, would give the model a label the SPA no longer shows.
	@Test
	void thePromptLabelsEachCodeOnceAsTheInterfaceDoes() {
		assertThat(COMMON.lines().filter(LABEL_LINE.asMatchPredicate()))
				.as("the label lines of src/main/resources/prompts/chat-system.st")
				.containsExactlyInAnyOrderElementsOf(CodeGroup.RETURNED.stream()
						.flatMap(group -> group.codes().stream().map(code -> line(group.key(), code)))
						.toList());
	}

	/// The model answers a request for a change from the ticket's allowed actions (chat ADR 0011), so an action the
	/// prompt does not explain is one whose absence tells the model nothing. The lines of labels are left out:
	/// `LINK` is also a changed field, and the label of `CLOSED` would stand for `CLOSE`.
	@Test
	void thePromptExplainsEveryTicketAction() {
		var rules = COMMON.lines().filter(LABEL_LINE.asMatchPredicate().negate())
				.collect(Collectors.joining("\n"));

		assertThat(Arrays.stream(TicketAction.values()).map(Enum::name)
				.filter(action -> !Pattern.compile("\\b" + action + "\\b").matcher(rules).find()))
				.as("the ticket actions the rules of src/main/resources/prompts/chat-system.st leave out")
				.isEmpty();
	}

	/// The rules of a variant's write tools stand where the one prompt had them, and the part of the variant without
	/// write tools stands last: both places were measured, and the other order failed evaluation cases (chat ADR 0024).
	@Test
	void aPartStandsInPlaceOfTheCommonPartsLineOrLast() {
		var common = resource("First rule.\n{{part}}\nLast rule.\n");
		var part = resource("The part's rule.\n");

		assertThat(SystemPrompt.compose("in-place", common, part).text())
				.isEqualTo("First rule.\nThe part's rule.\nLast rule.\n");
		assertThat(SystemPrompt.composeLast("last", common, part).text())
				.isEqualTo("First rule.\nLast rule.\nThe part's rule.\n");
	}

	@Test
	void aCommonPartWithoutOneLineForThePartIsRefused() {
		var part = resource("The part's rule.\n");

		assertThatIllegalStateException()
				.isThrownBy(() -> SystemPrompt.compose("none", resource("First rule.\n"), part))
				.withMessageContaining("needs one {{part}} line");
		assertThatIllegalStateException()
				.isThrownBy(() -> SystemPrompt.composeLast("two", resource("{{part}}\nA rule.\n{{part}}\n"), part))
				.withMessageContaining("needs one {{part}} line");
	}

	private static Resource resource(String text) {
		return new ByteArrayResource(text.getBytes(StandardCharsets.UTF_8));
	}

	private static String line(String group, Enum<?> code) {
		return "- %s: %s | %s".formatted(code.name(), label(EN, group, code), label(PL, group, code));
	}

	private static String label(JsonNode bundle, String group, Enum<?> code) {
		var label = bundle.path("tickets").path(group).path(code.name());
		assertThat(label.isString()).as("the SPA's label of %s.%s", group, code).isTrue();
		return label.asString();
	}

	private static String common() {
		try {
			return new ClassPathResource("prompts/chat-system.st").getContentAsString(StandardCharsets.UTF_8);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	private static JsonNode bundle(String language) {
		return JSON.readTree(Path.of("frontend", "src", "i18n", language, "common.json").toFile());
	}

	/// Codes the tools return, by the key of their labels under `tickets` in the SPA's `common` namespace. [ChatEval]
	/// fails an answer that writes one of them.
	record CodeGroup(String key, List<? extends Enum<?>> codes) {

		/// Every group of codes in the tools' results that an answer states. The `CREATED` field is not among them:
		/// [TicketLookup] leaves that entry out of a ticket's changes. Nor are the allowed actions: the model checks
		/// them before a write or a refusal and says what the user may do in words, and the SPA has no labels for them.
		static final List<CodeGroup> RETURNED = List.of(new CodeGroup("status", List.of(TicketStatus.values())),
				new CodeGroup("priority", List.of(TicketPriority.values())),
				new CodeGroup("category", List.of(TicketCategory.values())),
				new CodeGroup("relation", List.of(LinkRelation.values())),
				new CodeGroup("field", Arrays.stream(AuditedField.values())
						.filter(field -> field != AuditedField.CREATED)
						.toList()));

	}

}
