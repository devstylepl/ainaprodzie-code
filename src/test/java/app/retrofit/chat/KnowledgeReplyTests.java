package app.retrofit.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import app.retrofit.knowledge.KnowledgeMatch;
import app.retrofit.knowledge.KnowledgeResult;
import app.retrofit.knowledge.KnowledgeVisibility;
import app.retrofit.knowledge.SourceKind;

/// What [KnowledgeAnswerEval] reads from an answer: the sources its citations name, numbered through the turn's
/// searches as the `sources` events number them, and the sources as the judge reads them.
class KnowledgeReplyTests {

	private static final KnowledgeResult BILLING = article("billing-and-plans", "Billing, plans and invoices",
			"Switching from monthly to annual billing", "Annual billing costs the price of ten months.");

	private static final KnowledgeResult FAQ = article("faq", "Frequently asked questions", null,
			"Short answers to the questions support hears most often.");

	private static final KnowledgeResult TICKET = new KnowledgeResult(UUID.randomUUID(), SourceKind.TICKET,
			"RET-1024", "CSV export shows garbled characters in Excel", List.of(), null, LocalDate.of(2026, 10, 18),
			KnowledgeVisibility.ORGANIZATION, UUID.randomUUID(), "The export opens as one column.",
			"Use Export > CSV (Excel compatible).", KnowledgeMatch.CLOSE);

	@Test
	void aCitationNamesTheSourceOfItsNumberThroughTheTurnsSearches() {
		var reply = new KnowledgeReply(List.of(search("annual billing"), new ChatEvent.Sources(0, 1, List.of(BILLING,
				FAQ)), search("csv in excel"), new ChatEvent.Sources(1, 3, List.of(TICKET)),
				new ChatEvent.Token("Use the Excel compatible export [3]; annual billing costs ten months "),
				new ChatEvent.Token("[1]."), new ChatEvent.Done()));

		assertThat(reply.citedSources()).containsExactly("billing-and-plans", "RET-1024");
		assertThat(reply.knowledgeQueries()).containsExactly("annual billing", "csv in excel");
	}

	@Test
	void aCitationOfSeveralNumbersNamesEachAndANumberWithoutASourceNamesNone() {
		var reply = new KnowledgeReply(List.of(search("guests"), new ChatEvent.Sources(0, 1, List.of(BILLING, FAQ)),
				new ChatEvent.Token("Guests are free [1, 2][7]."), new ChatEvent.Done()));

		assertThat(reply.citedSources()).containsExactly("billing-and-plans", "faq");
	}

	@Test
	void theJudgeReadsEachSourceWithItsNumberTitleSectionAndDate() {
		var reply = new KnowledgeReply(List.of(search("annual billing"), new ChatEvent.Sources(0, 1, List.of(BILLING,
				FAQ)), search("csv in excel"), new ChatEvent.Sources(1, 3, List.of(TICKET)), new ChatEvent.Done()));

		assertThat(reply.judgedSources()).containsExactly("""
				[1] Billing, plans and invoices > Switching from monthly to annual billing (updated 2026-09-30)
				Annual billing costs the price of ten months.""", """
				[2] Frequently asked questions (updated 2026-09-30)
				Short answers to the questions support hears most often.""", """
				[3] Ticket RET-1024: CSV export shows garbled characters in Excel (updated 2026-10-18)
				The export opens as one column.

				Resolution: Use Export > CSV (Excel compatible).""");
	}

	private static ChatEvent.ToolCall search(String query) {
		return new ChatEvent.ToolCall(KnowledgeTools.SEARCH_KNOWLEDGE, Map.of("query", query));
	}

	private static KnowledgeResult article(String id, String title, @Nullable String heading, String text) {
		return new KnowledgeResult(UUID.randomUUID(), SourceKind.ARTICLE, id, title,
				heading == null ? List.of() : List.of(heading), "Product documentation", LocalDate.of(2026, 9, 30),
				KnowledgeVisibility.PUBLIC, null, text, null, KnowledgeMatch.CLOSE);
	}

}
