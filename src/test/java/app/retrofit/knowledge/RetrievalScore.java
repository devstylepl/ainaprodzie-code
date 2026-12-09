package app.retrofit.knowledge;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.DoubleStream;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/// The retrieval evaluation's scores over its dataset (knowledge ADR 0007). A chunk counts as found when the search
/// returns it: among the first five and within the distance threshold. Recall at five is the share of a query's
/// expected chunks found, the mean reciprocal rank one over the rank of the first expected chunk found, both averaged
/// over the queries that expect a chunk. A question the knowledge base cannot answer expects none: it counts in
/// neither score, misses when anything is found, and bounds the threshold (knowledge ADR 0008).
final class RetrievalScore {

	static final int TOP = 5;

	/// One chunk a search ranked, by its label (`billing-and-plans#3`, `RET-1024`), and its distance to the query.
	record Hit(String chunk, double distance) {
	}

	/// One query of the dataset as it ran: what the masker made of it, the chunks expected among the first five, and
	/// the chunks the search ranked, nearest first, without a threshold and possibly more than five.
	record Query(String text, String audience, String maskedText, Set<String> expected, List<Hit> ranked) {

		boolean answerable() {
			return !expected.isEmpty();
		}

	}

	private final List<Query> queries;

	private final double maxDistance;

	RetrievalScore(List<Query> queries, double maxDistance) {
		this.queries = List.copyOf(queries);
		this.maxDistance = maxDistance;
	}

	double recallAtFive() {
		return average(answerable().mapToDouble(query -> (double) found(query).stream()
				.filter(hit -> query.expected().contains(hit.chunk()))
				.count() / query.expected().size()));
	}

	double meanReciprocalRank() {
		return average(answerable().mapToDouble(query -> {
			var found = found(query);
			return IntStream.range(0, found.size())
					.filter(index -> query.expected().contains(found.get(index).chunk()))
					.mapToDouble(index -> 1.0 / (index + 1))
					.findFirst()
					.orElse(0);
		}));
	}

	/// The answerable queries that did not find all their expected chunks, and the unanswerable ones that found any.
	List<Query> misses() {
		return queries.stream().filter(this::missed).toList();
	}

	/// The largest threshold, in hundredths, below the nearest chunk of every question the knowledge base cannot
	/// answer: the search returns a chunk at exactly the threshold, so the threshold stays below it.
	double largestThreshold() {
		var nearest = nearestToAnUnanswerableQuestion()
				.orElseThrow(() -> new IllegalStateException("The dataset has no question it cannot answer"));
		var floor = BigDecimal.valueOf(nearest).setScale(2, RoundingMode.FLOOR);
		return (floor.doubleValue() < nearest ? floor : floor.subtract(new BigDecimal("0.01"))).doubleValue();
	}

	String render() {
		var unanswerable = queries.stream().filter(query -> !query.answerable()).count();
		var text = new StringBuilder(String.format(Locale.ROOT,
				"Distance threshold %.2f: recall@5 %.3f, MRR %.3f over %d queries, and %d question(s) the knowledge"
						+ " base cannot answer.%n%n",
				maxDistance, recallAtFive(), meanReciprocalRank(), queries.size() - unanswerable, unanswerable));
		nearestToAnUnanswerableQuestion().ifPresent(nearest -> text.append(String.format(Locale.ROOT,
				"Nearest chunk to a question the knowledge base cannot answer: %.3f, so the largest threshold that"
						+ " keeps those questions empty is %.2f.%n",
				nearest, largestThreshold())));
		text.append(String.format(Locale.ROOT, "Expected chunks among the first five: %s.%n",
				expectedDistances()));

		text.append("\n## Misses\n\n");
		var misses = misses();
		if (misses.isEmpty()) {
			text.append("None.\n");
		}
		misses.forEach(query -> text.append("- ").append(describe(query)).append(": ").append(whatMissed(query))
				.append('\n'));

		text.append("\n## Queries\n\n| Query (audience) | Expected | First five |\n|---|---|---|\n");
		queries.forEach(query -> text.append("| ").append(describe(query).replace("|", "\\|")).append(" | ")
				.append(query.answerable() ? query.expected().stream()
						.sorted()
						.map(chunk -> chunk + " " + rankOf(query, chunk))
						.collect(Collectors.joining(", ")) : "nothing")
				.append(" | ")
				.append(query.ranked().stream()
						.limit(TOP)
						.map(hit -> String.format(Locale.ROOT, "%s %.3f", hit.chunk(), hit.distance()))
						.collect(Collectors.joining(", ")))
				.append(" |\n"));
		return text.toString();
	}

	private Stream<Query> answerable() {
		return queries.stream().filter(Query::answerable);
	}

	private List<Hit> found(Query query) {
		return query.ranked().stream().limit(TOP).filter(hit -> hit.distance() <= maxDistance).toList();
	}

	private boolean missed(Query query) {
		var foundChunks = found(query).stream().map(Hit::chunk).collect(Collectors.toSet());
		return query.answerable() ? !foundChunks.containsAll(query.expected()) : !foundChunks.isEmpty();
	}

	private OptionalDouble nearestToAnUnanswerableQuestion() {
		return queries.stream()
				.filter(query -> !query.answerable() && !query.ranked().isEmpty())
				.mapToDouble(query -> query.ranked().getFirst().distance())
				.min();
	}

	private String expectedDistances() {
		var distances = answerable().flatMap(query -> query.ranked().stream()
				.limit(TOP)
				.filter(hit -> query.expected().contains(hit.chunk())))
				.mapToDouble(Hit::distance)
				.summaryStatistics();
		return distances.getCount() == 0 ? "none"
				: String.format(Locale.ROOT, "%d at distances %.3f to %.3f", distances.getCount(),
						distances.getMin(), distances.getMax());
	}

	private static String describe(Query query) {
		var text = "**" + query.text() + "** (" + query.audience() + ")";
		return query.maskedText().equals(query.text()) ? text
				: text + ", masked as \"" + query.maskedText() + "\"";
	}

	private String whatMissed(Query query) {
		if (!query.answerable()) {
			return "found " + found(query).stream()
					.map(hit -> String.format(Locale.ROOT, "%s at distance %.3f", hit.chunk(), hit.distance()))
					.collect(Collectors.joining(", "));
		}
		var foundChunks = found(query).stream().map(Hit::chunk).collect(Collectors.toSet());
		return query.expected().stream()
				.filter(chunk -> !foundChunks.contains(chunk))
				.sorted()
				.map(chunk -> chunk + " " + rankOf(query, chunk))
				.collect(Collectors.joining(", "));
	}

	/// Where the search ranked the chunk, also past the first five or beyond the threshold.
	private static String rankOf(Query query, String chunk) {
		return IntStream.range(0, query.ranked().size())
				.filter(index -> query.ranked().get(index).chunk().equals(chunk))
				.mapToObj(index -> String.format(Locale.ROOT, "at rank %d, distance %.3f", index + 1,
						query.ranked().get(index).distance()))
				.findFirst()
				.orElse("not among the first " + query.ranked().size());
	}

	private static double average(DoubleStream values) {
		return values.average().orElse(0);
	}

}
