package app.retrofit.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import app.retrofit.organization.Caller;
import app.retrofit.organization.Person;
import reactor.core.publisher.Sinks;
import tools.jackson.databind.json.JsonMapper;

/// What the model reads of a tool's result (chat ADR 0009), with a directory nobody is in unless a test says so, so
/// only the people the result names in its own fields become placeholders.
class PseudonymizingToolCallbackTests {

	private static final UUID SAM = UUID.randomUUID();

	private static final UUID NAMESAKE = UUID.randomUUID();

	/// A ticket by one Sam Lee, on which another Sam Lee commented and wrote the first one's name.
	private static final String TWO_SAMS = """
			{"summary":{"author":"Sam Lee","authorId":"%s","assignee":null,"assigneeId":null},
			"latestComments":[{"author":"Sam Lee","authorId":"%s","body":"Sam Lee asked first."}]}"""
			.formatted(SAM, NAMESAKE);

	private final JsonMapper json = JsonMapper.builder().build();

	private final Conversation conversation = new Conversation("a-conversation",
			MessageWindowChatMemory.builder().build(), Clock.systemUTC());

	private final List<String> inputs = new ArrayList<>();

	private final List<ToolContext> contexts = new ArrayList<>();

	@Test
	void theAssigneesOfAnAssigneeChangeArePersonsAndAnotherChangesValuesAreNot() {
		var result = """
				{"changes":[
				{"actor":"Ann Lee","field":"ASSIGNEE","oldValue":"Bob Ray","newValue":"Cy Moe"},
				{"actor":"Ann Lee","field":"TITLE","oldValue":"Printer","newValue":"Scanner"}]}""";

		var read = tool(result).call("{}", context(true));

		assertThat(read).doesNotContain("Ann Lee", "Bob Ray", "Cy Moe")
				.contains("\"oldValue\":\"<PERSON_2>\"", "\"newValue\":\"<PERSON_3>\"", "\"oldValue\":\"Printer\"");
	}

	/// The comment's text names a Sam Lee without saying which, so it reads as neither of the two.
	@Test
	void twoPeopleWithOneNameReadAsTwoPlaceholdersAndTheirIdsStayBehind() {
		var read = tool(TWO_SAMS).call("{}", context(true));

		assertThat(json.readTree(read)).isEqualTo(json.readTree("""
				{"summary":{"author":"<PERSON_1>","assignee":null},
				"latestComments":[{"author":"<PERSON_2>","body":"<PERSON_3> asked first."}]}"""));
	}

	/// An assignee change keeps its assignees by name only.
	@Test
	void aNameWithoutAnIdIsTheOnePersonTheResultGivesByThatName() {
		var result = """
				{"changes":[{"actor":"Ann Lee","actorId":"%s","field":"ASSIGNEE","oldValue":null,"newValue":"Sam Lee"}],
				"summary":{"assignee":"Sam Lee","assigneeId":"%s"}}""".formatted(UUID.randomUUID(), SAM);

		var read = json.readTree(tool(result).call("{}", context(true)));

		assertThat(read.get("changes").get(0).get("newValue")).isEqualTo(read.get("summary").get("assignee"));
		assertThat(conversation.pseudonyms().personBehind(read.get("summary").get("assignee").asString()))
				.isEqualTo(SAM);
	}

	@Test
	void aTurnThatDoesNotProtectPersonalDataReadsTheNamesAndNoIds() {
		var read = tool(TWO_SAMS).call("{}", context(false));

		assertThat(json.readTree(read)).isEqualTo(json.readTree("""
				{"summary":{"author":"Sam Lee","assignee":null},
				"latestComments":[{"author":"Sam Lee","body":"Sam Lee asked first."}]}"""));
	}

	@Test
	void aPlaceholderOfAPersonReachesTheToolAsTheirNameWithThePersonBesideIt() {
		var tool = tool(TWO_SAMS);
		tool.call("{}", context(true));

		var context = context(true);
		tool.call("{\"assignee\":\"<PERSON_2>\",\"body\":\"For <PERSON_1>.\"}", context);

		assertThat(json.readTree(inputs.getLast()))
				.isEqualTo(json.readTree("{\"assignee\":\"Sam Lee\",\"body\":\"For Sam Lee.\"}"));
		assertThat(PseudonymizingToolCallback.person(contexts.getLast(), "Sam Lee")).isEqualTo(NAMESAKE);
		assertThat(PseudonymizingToolCallback.person(contexts.getLast(), "For Sam Lee.")).isNull();
		assertThat(ChatTurn.of(contexts.getLast())).isSameAs(ChatTurn.of(context));
	}

	/// The switch turned off during a conversation leaves the placeholders it gave out: the model still writes one
	/// from memory, and the tool gets the person.
	@Test
	void aPlaceholderOfAPersonStillReachesTheToolWithThePersonAfterTheSwitchIsTurnedOff() {
		var tool = tool(TWO_SAMS);
		tool.call("{}", context(true));

		tool.call("{\"assignee\":\"<PERSON_2>\"}", context(false));

		assertThat(json.readTree(inputs.getLast())).isEqualTo(json.readTree("{\"assignee\":\"Sam Lee\"}"));
		assertThat(PseudonymizingToolCallback.person(contexts.getLast(), "Sam Lee")).isEqualTo(NAMESAKE);
	}

	@Test
	void aNameThatStandsForNoOnePersonReachesTheToolAlone() {
		var tool = tool(TWO_SAMS);
		tool.call("{}", context(true));

		tool.call("{\"assignee\":\"<PERSON_3>\"}", context(true));
		tool.call("{\"assignee\":\"Sam Lee\"}", context(true));
		tool.call("{\"assignee\":\"<PERSON_1>\",\"reviewer\":\"<PERSON_2>\"}", context(true));

		assertThat(contexts.subList(1, 4))
				.allSatisfy(context -> assertThat(PseudonymizingToolCallback.person(context, "Sam Lee")).isNull());
	}

	/// The directory's name is the placeholder of the person a field of the result gives by id, in any text of it, and
	/// a user no field names is the person the directory gives. A name two people of the directory share is nobody.
	@Test
	void aNameOfTheDirectoryInAnyTextIsThePersonTheResultOrTheDirectoryGives() {
		var result = """
				{"summary":{"assignee":"Sam Lee","assigneeId":"%s"},
				"latestComments":[{"body":"Przekazane Samowi Lee.","internal":"Cy Moe asked Ann Poe."}]}"""
				.formatted(SAM);
		var cy = UUID.randomUUID();
		var directory = new PeopleDirectory(List.of(new Person(SAM, "Sam Lee"), new Person(cy, "Cy Moe"),
				new Person(UUID.randomUUID(), "Ann Poe"), new Person(UUID.randomUUID(), "Ann Poe")));

		var read = json.readTree(tool(result).call("{}", context(directory, true)));

		var assignee = read.get("summary").get("assignee").asString();
		assertThat(read.get("latestComments").get(0).get("body").asString()).isEqualTo("Przekazane " + assignee + ".");
		assertThat(read.get("latestComments").get(0).get("internal").asString())
				.isEqualTo("<PERSON_2> asked <PERSON_3>.");
		assertThat(conversation.pseudonyms().personBehind(assignee)).isEqualTo(SAM);
		assertThat(conversation.pseudonyms().personBehind("<PERSON_2>")).isEqualTo(cy);
		assertThat(conversation.pseudonyms().personBehind("<PERSON_3>")).isNull();
	}

	/// The audit history keeps the assignees of a change by name only; the directory says who a name is.
	@Test
	void anAssigneeOfAnAssigneeChangeIsTheOnePersonOfTheDirectoryWhoHasTheName() {
		var result = """
				{"changes":[{"actor":"Ann Lee","field":"ASSIGNEE","oldValue":"Sam Lee","newValue":null}]}""";
		var directory = new PeopleDirectory(List.of(new Person(SAM, "Sam Lee")));

		var read = json.readTree(tool(result).call("{}", context(directory, true)));

		assertThat(conversation.pseudonyms().personBehind(read.get("changes").get(0).get("oldValue").asString()))
				.isEqualTo(SAM);
	}

	/// The user typed the name before any tool result gave it, and the tool still gets the person, with no look-up.
	@Test
	void aNameOfTheDirectoryThatOnePersonHasReachesTheToolWithThePersonBesideIt() {
		var directory = new PeopleDirectory(List.of(new Person(SAM, "Sam Lee")));
		var question = conversation.pseudonyms().pseudonymize("Assign it to Sam Lee", directory);

		tool("{}").call("{\"assignee\":\"<PERSON_1>\"}", context(directory, true));

		assertThat(question).isEqualTo("Assign it to <PERSON_1>");
		assertThat(json.readTree(inputs.getLast())).isEqualTo(json.readTree("{\"assignee\":\"Sam Lee\"}"));
		assertThat(PseudonymizingToolCallback.person(contexts.getLast(), "Sam Lee")).isEqualTo(SAM);
	}

	private ToolContext context(boolean protectsPersonalData) {
		return context(PeopleDirectory.EMPTY, protectsPersonalData);
	}

	private ToolContext context(PeopleDirectory people, boolean protectsPersonalData) {
		return new ToolContext(new ChatTurn(new Caller.Support(UUID.randomUUID()), conversation, people,
				protectsPersonalData, Sinks.many().unicast().onBackpressureBuffer(), BigDecimal.ONE).toolContext());
	}

	/// A tool that answers `result` and records what it was called with.
	private PseudonymizingToolCallback tool(String result) {
		var definition = ToolDefinition.builder().name("getTicket").description("A ticket").inputSchema("{}").build();
		ToolCallback tool = new ToolCallback() {

			@Override
			public ToolDefinition getToolDefinition() {
				return definition;
			}

			@Override
			public String call(String toolInput) {
				return result;
			}

			@Override
			public String call(String toolInput, ToolContext toolContext) {
				inputs.add(toolInput);
				contexts.add(toolContext);
				return result;
			}

		};
		return new PseudonymizingToolCallback(tool, json);
	}

}
