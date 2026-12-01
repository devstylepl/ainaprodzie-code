package app.retrofit.chat;

import static app.retrofit.chat.PeopleDirectoryTests.directoryOf;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import app.retrofit.organization.Person;

/// The placeholders of one conversation (chat ADR 0009), on texts small enough to count the offsets by hand.
class PseudonymsTests {

	private final Pseudonyms pseudonyms = new Pseudonyms();

	private final PeopleDirectory directory = directoryOf("Adam Lee", "Bob Ray");

	@Test
	void aPersonOfTheDirectoryIsNumberedOnceWhateverTheCaseOfTheirName() {
		var pseudonymized = pseudonyms.pseudonymize("Adam Lee, Bob Ray, Adama Lee, Adam Lee", directory);

		assertThat(pseudonymized).isEqualTo("<PERSON_1>, <PERSON_2>, <PERSON_1>, <PERSON_1>");
	}

	/// A tool result's field names the person as the directory does, so both give one placeholder.
	@Test
	void aPersonOfTheDirectoryAndTheSameNameFromAFieldShareAPlaceholder() {
		pseudonyms.personNamed("Bob Ray", directory);

		assertThat(pseudonyms.pseudonymize("Bob Ray and Boba Raya", directory)).isEqualTo("<PERSON_1> and <PERSON_1>");
		assertThat(pseudonyms.restore("<PERSON_1>")).isEqualTo("Bob Ray");
	}

	@Test
	void theUserReadsTheDirectoryNameWhereTheQuestionHadAnotherCaseOfIt() {
		var pseudonymized = pseudonyms.pseudonymize("Czy to Adama Lee?", directory);

		assertThat(pseudonymized).isEqualTo("Czy to <PERSON_1>?");
		assertThat(pseudonyms.restore(pseudonymized)).isEqualTo("Czy to Adam Lee?");
	}

	/// An address is no person here: the gateway masks it (chat ADR 0017).
	@Test
	void anEmailAddressIsLeftAsWritten() {
		assertThat(pseudonyms.pseudonymize("Mail adam.lee@x.example", directory)).isEqualTo("Mail adam.lee@x.example");
	}

	@Test
	void aValueTheConversationKnowsIsReplacedWhereverItStandsAsAWholeWord() {
		pseudonyms.personNamed("Al", PeopleDirectory.EMPTY);

		assertThat(pseudonyms.pseudonymize("Also ask Al, then Alan.", PeopleDirectory.EMPTY)).isEqualTo(
				"Also ask <PERSON_1>, then Alan.");
	}

	/// A name that is a part of a longer name of the directory is the longer name where they start together.
	@Test
	void ofSpansThatStartTogetherTheLongerIsKept() {
		pseudonyms.personNamed("Adam", PeopleDirectory.EMPTY);

		assertThat(pseudonyms.pseudonymize("Adam Lee, Adam", directory)).isEqualTo("<PERSON_2>, <PERSON_1>");
	}

	/// An empty name as a known value would match at every position and never stop.
	@Test
	void aBlankNameGetsNoPlaceholder() {
		pseudonyms.personNamed("", PeopleDirectory.EMPTY);
		pseudonyms.personNamed(" ", PeopleDirectory.EMPTY);

		assertThat(pseudonyms.pseudonymize("Ask  Ann", PeopleDirectory.EMPTY)).isEqualTo("Ask  Ann");
	}

	@Test
	void aPlaceholderTheConversationNeverGaveOutStaysAsItIs() {
		pseudonyms.personNamed("Ann", PeopleDirectory.EMPTY);

		assertThat(pseudonyms.restore("<PERSON_1> and <PERSON_2>")).isEqualTo("Ann and <PERSON_2>");
	}

	/// Read before the conversation gives `<PERSON_1>` out, the text still never becomes that person.
	@Test
	void aTextThatLooksLikeAPlaceholderIsRestoredAsItIs() {
		var quoted = pseudonyms.pseudonymize("Log: <PERSON_1>, <PERSON\\_1>, <PLACEHOLDER_1>", PeopleDirectory.EMPTY);
		pseudonyms.personNamed("Ann", PeopleDirectory.EMPTY);

		assertThat(quoted).isEqualTo("Log: <PLACEHOLDER_1>, <PLACEHOLDER_2>, <PLACEHOLDER_3>");
		assertThat(pseudonyms.restore(quoted + " <PERSON_1>"))
				.isEqualTo("Log: <PERSON_1>, <PERSON\\_1>, <PLACEHOLDER_1> Ann");
	}

	@Test
	void twoPeopleWithOneNameHaveAPlaceholderEachAndTheUserReadsTheNameForBoth() {
		var first = pseudonyms.person(UUID.randomUUID(), "Sam Lee");
		var second = pseudonyms.person(UUID.randomUUID(), "Sam Lee");

		assertThat(List.of(first, second)).containsExactly("<PERSON_1>", "<PERSON_2>");
		assertThat(pseudonyms.restore(first + " and " + second)).isEqualTo("Sam Lee and Sam Lee");
	}

	@Test
	void aPersonKeepsTheirPlaceholderAndItStandsForThem() {
		var sam = UUID.randomUUID();

		assertThat(pseudonyms.person(sam, "Sam Lee")).isEqualTo(pseudonyms.person(sam, "Sam Lee"));
		assertThat(pseudonyms.personBehind("<PERSON_1>")).isEqualTo(sam);
		assertThat(pseudonyms.personBehind("<PERSON\\_1>")).isEqualTo(sam);
	}

	@Test
	void aNameInATextIsTheOnePersonKnownByIt() {
		var sam = UUID.randomUUID();
		pseudonyms.person(sam, "Sam Lee");

		var read = pseudonyms.pseudonymize("Ask Sam Lee, then Sama Lee again.", directoryOf("Sam Lee"));

		assertThat(read).isEqualTo("Ask <PERSON_1>, then <PERSON_1> again.");
		assertThat(pseudonyms.personBehind("<PERSON_1>")).isEqualTo(sam);
	}

	/// The text does not say which of them it means, so its placeholder stands for the name alone.
	@Test
	void aNameInATextThatTwoKnownPeopleShareIsNeitherOfThem() {
		pseudonyms.person(UUID.randomUUID(), "Sam Lee");
		pseudonyms.person(UUID.randomUUID(), "Sam Lee");

		var read = pseudonyms.pseudonymize("Ask Sam Lee.", PeopleDirectory.EMPTY);

		assertThat(read).isEqualTo("Ask <PERSON_3>.");
		assertThat(pseudonyms.personBehind("<PERSON_3>")).isNull();
		assertThat(pseudonyms.restore(read)).isEqualTo("Ask Sam Lee.");
	}

	/// Memory is never rewritten: what the model read as one person stays that person.
	@Test
	void aTextReadBeforeANamesakeAppearedKeepsThePlaceholderItGot() {
		var sam = UUID.randomUUID();
		pseudonyms.person(sam, "Sam Lee");
		var read = pseudonyms.pseudonymize("Ask Sam Lee.", PeopleDirectory.EMPTY);

		pseudonyms.person(UUID.randomUUID(), "Sam Lee");

		assertThat(pseudonyms.personBehind(read.substring(4, read.length() - 1))).isEqualTo(sam);
		assertThat(pseudonyms.restore(read)).isEqualTo("Ask Sam Lee.");
	}

	/// A name only a text gave, such as one the user typed, is looked up by whoever receives it.
	@Test
	void aNameNoToolResultGaveByIdStandsForNobody() {
		pseudonyms.personNamed("Sam Lee", PeopleDirectory.EMPTY);

		assertThat(pseudonyms.pseudonymize("Ask Sam Lee.", PeopleDirectory.EMPTY)).isEqualTo("Ask <PERSON_1>.");
		assertThat(pseudonyms.personBehind("<PERSON_1>")).isNull();
		assertThat(pseudonyms.personBehind("Sam Lee")).isNull();
	}

	/// The directory gives the person: the placeholder a tool result gives them later by id, which the user reads as
	/// the name.
	@Test
	void aNameOfTheDirectoryThatOnePersonHasIsThatPerson() {
		var sam = UUID.randomUUID();

		var read = pseudonyms.pseudonymize("Ask Sama Lee.", new PeopleDirectory(List.of(new Person(sam, "Sam Lee"))));

		assertThat(read).isEqualTo("Ask <PERSON_1>.");
		assertThat(pseudonyms.personBehind("<PERSON_1>")).isEqualTo(sam);
		assertThat(pseudonyms.person(sam, "Sam Lee")).isEqualTo("<PERSON_1>");
		assertThat(pseudonyms.restore(read)).isEqualTo("Ask Sam Lee.");
	}

	/// The text does not say which of them it means, and no tool result has given either.
	@Test
	void aNameOfTheDirectoryThatSeveralPeopleShareStandsForTheNameAlone() {
		var read = pseudonyms.pseudonymize("Ask Sama Lee.", directoryOf("Sam Lee", "Sam Lee"));

		assertThat(read).isEqualTo("Ask <PERSON_1>.");
		assertThat(pseudonyms.personBehind("<PERSON_1>")).isNull();
		assertThat(pseudonyms.restore(read)).isEqualTo("Ask Sam Lee.");
	}

	/// What the conversation knows comes first: of the two the directory holds, the one a tool result gave by id.
	@Test
	void aNameOfTheDirectoryThatSeveralPeopleShareIsTheOnePersonTheConversationKnowsByIt() {
		var sam = UUID.randomUUID();
		pseudonyms.person(sam, "Sam Lee");

		var read = pseudonyms.pseudonymize("Ask Sama Lee.",
				new PeopleDirectory(List.of(new Person(sam, "Sam Lee"), new Person(UUID.randomUUID(), "Sam Lee"))));

		assertThat(read).isEqualTo("Ask <PERSON_1>.");
		assertThat(pseudonyms.personBehind("<PERSON_1>")).isEqualTo(sam);
	}

	/// The directory decides only a name the conversation knows nobody by: two known people are a question to ask,
	/// though the asker's directory holds one of them.
	@Test
	void aNameTwoKnownPeopleShareIsNeitherOfThemThoughTheDirectoryHoldsOne() {
		var sam = UUID.randomUUID();
		pseudonyms.person(sam, "Sam Lee");
		pseudonyms.person(UUID.randomUUID(), "Sam Lee");

		var read = pseudonyms.pseudonymize("Ask Sam Lee.", new PeopleDirectory(List.of(new Person(sam, "Sam Lee"))));

		assertThat(read).isEqualTo("Ask <PERSON_3>.");
		assertThat(pseudonyms.personBehind("<PERSON_3>")).isNull();
	}

	/// The audit history keeps an assignee by name only, and the directory says who that is.
	@Test
	void aNameAToolResultGivesWithoutAnIdIsTheOnePersonOfTheDirectoryWhoHasIt() {
		var sam = UUID.randomUUID();

		pseudonyms.personNamed("Sam Lee", new PeopleDirectory(List.of(new Person(sam, "Sam Lee"))));

		assertThat(pseudonyms.personBehind("<PERSON_1>")).isEqualTo(sam);
	}

	/// What the conversation knows comes first: the person whom a tool result gave by id, whatever case the question
	/// writes their name in.
	@Test
	void aNameOfTheDirectoryInAnotherCaseIsTheOnePersonTheConversationKnowsByIt() {
		var sam = UUID.randomUUID();
		pseudonyms.person(sam, "Sam Lee");

		var read = pseudonyms.pseudonymize("Ask Sama Lee.", directoryOf("Sam Lee"));

		assertThat(read).isEqualTo("Ask <PERSON_1>.");
		assertThat(pseudonyms.personBehind("<PERSON_1>")).isEqualTo(sam);
	}

	@Test
	void onlyAnEndThatCanStillBecomeAPlaceholderIsUnfinished() {
		assertThat(Pseudonyms.unfinishedPlaceholderStart("Ask <PER", 0)).isEqualTo(4);
		assertThat(Pseudonyms.unfinishedPlaceholderStart("Ask <PERSON\\", 0)).isEqualTo(4);
		assertThat(Pseudonyms.unfinishedPlaceholderStart("Ask <", 0)).isEqualTo(4);
		assertThat(Pseudonyms.unfinishedPlaceholderStart("1 < 2", 0)).isEqualTo(5);
		assertThat(Pseudonyms.unfinishedPlaceholderStart("Ask <PERSON_1>", 0)).isEqualTo(14);
	}

}
