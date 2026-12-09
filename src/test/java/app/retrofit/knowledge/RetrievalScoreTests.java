package app.retrofit.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import app.retrofit.knowledge.RetrievalScore.Hit;
import app.retrofit.knowledge.RetrievalScore.Query;

/// The retrieval evaluation's scores over its dataset (knowledge ADR 0007): recall at five and the mean reciprocal
/// rank count what the search returns, the first five chunks within the distance threshold, and a question the
/// knowledge base cannot answer sets how large the threshold may be (knowledge ADR 0008).
class RetrievalScoreTests {

	@Test
	void recallAtFiveIsTheShareOfExpectedChunksAmongTheFirstFiveAveragedOverTheQueries() {
		var score = new RetrievalScore(List.of(
				query("How do I change the plan?", Set.of("billing#2", "billing#3"), hit("billing#2", 0.20),
						hit("faq#7", 0.21), hit("faq#2", 0.22), hit("billing#1", 0.23), hit("billing#0", 0.24),
						hit("billing#3", 0.25)),
				query("Where are the invoices?", Set.of("billing#4"), hit("faq#7", 0.10), hit("billing#4", 0.20))),
				0.35);

		assertThat(score.recallAtFive()).isCloseTo(0.75, within(1e-9));
	}

	@Test
	void aChunkBeyondTheDistanceThresholdIsNotFoundBecauseTheSearchDoesNotReturnIt() {
		var score = new RetrievalScore(List.of(
				query("Jak zmienić plan na roczny?", Set.of("billing#3"), hit("billing#3", 0.38))), 0.35);

		assertThat(score.recallAtFive()).isZero();
		assertThat(score.meanReciprocalRank()).isZero();
	}

	@Test
	void theMeanReciprocalRankAveragesOneOverTheRankOfTheFirstExpectedChunk() {
		var score = new RetrievalScore(List.of(
				query("Q1", Set.of("a"), hit("x", 0.1), hit("a", 0.2)),
				query("Q2", Set.of("b"), hit("b", 0.1)),
				query("Q3", Set.of("c"), hit("x", 0.1), hit("y", 0.2), hit("z", 0.2), hit("w", 0.3), hit("v", 0.3),
						hit("c", 0.3))),
				0.35);

		assertThat(score.meanReciprocalRank()).isCloseTo(0.5, within(1e-9));
	}

	@Test
	void aQuestionTheKnowledgeBaseCannotAnswerCountsInNeitherScoreAndMissesWhenAnythingIsWithinTheThreshold() {
		var answered = query("Where are the invoices?", Set.of("billing#4"), hit("billing#4", 0.2));
		var unanswerable = query("Can I use the mobile app offline?", Set.of(), hit("faq#3", 0.34));

		var score = new RetrievalScore(List.of(answered, unanswerable), 0.35);

		assertThat(score.recallAtFive()).isEqualTo(1.0);
		assertThat(score.meanReciprocalRank()).isEqualTo(1.0);
		assertThat(score.misses()).containsExactly(unanswerable);
	}

	@Test
	void theLargestThresholdIsTheLargestHundredthBelowTheNearestChunkOfAnyQuestionTheKnowledgeBaseCannotAnswer() {
		var score = new RetrievalScore(List.of(
				query("Can I use the mobile app offline?", Set.of(), hit("faq#3", 0.364)),
				query("Czy aplikacja mobilna działa offline?", Set.of(), hit("faq#3", 0.47)),
				query("Where are the invoices?", Set.of("billing#4"), hit("billing#4", 0.2))), 0.35);

		assertThat(score.largestThreshold()).isEqualTo(0.36);
	}

	@Test
	void aThresholdEqualToTheNearestDistanceWouldReturnThatChunkSoTheLargestIsOneHundredthBelow() {
		var score = new RetrievalScore(List.of(
				query("Can I use the mobile app offline?", Set.of(), hit("faq#3", 0.36))), 0.35);

		assertThat(score.largestThreshold()).isEqualTo(0.35);
	}

	@Test
	void theReportListsTheMissesWithWhereTheirExpectedChunksRanked() {
		var score = new RetrievalScore(List.of(
				query("Jak przenieść zadanie do innego projektu?", Set.of("projects-and-permissions#3", "RET-1011"),
						hit("projects-and-permissions#3", 0.31), hit("faq#3", 0.33), hit("RET-1011", 0.37)),
				query("Where are the invoices?", Set.of("billing#4"), hit("billing#4", 0.2))), 0.35);

		var report = score.render();
		var misses = report.substring(report.indexOf("## Misses"), report.indexOf("## Queries"));

		assertThat(report).contains("recall@5 0.750, MRR 1.000 over 2 queries");
		assertThat(misses).containsSubsequence("Jak przenieść zadanie do innego projektu?",
				"RET-1011 at rank 3, distance 0.370").doesNotContain("Where are the invoices?");
	}

	@Test
	void theReportShowsWhatTheMaskerMadeOfAQuery() {
		var score = new RetrievalScore(List.of(new Query("Jak zmienić plan na roczny?", "Support",
				"<PERSON> plan na roczny?", Set.of("billing#3"), List.of(hit("billing#3", 0.38)))), 0.35);

		assertThat(score.render()).contains("masked as \"<PERSON> plan na roczny?\"");
	}

	private static Query query(String text, Set<String> expected, Hit... ranked) {
		return new Query(text, "Support", text, expected, List.of(ranked));
	}

	private static Hit hit(String chunk, double distance) {
		return new Hit(chunk, distance);
	}

}
