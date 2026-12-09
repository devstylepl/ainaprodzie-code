package app.retrofit.chat;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import app.retrofit.knowledge.KnowledgeResult;
import app.retrofit.knowledge.SourceKind;

/// One answer of the chat as [KnowledgeAnswerEval] reads it: its tool calls, its text, and the sources of the
/// knowledge base its searches found, numbered through the turn as the answer cites them (knowledge ADR 0005).
record KnowledgeReply(List<ChatEvent> events) {

	/// `[1]`, `[2][3]` or `[1, 2]`.
	private static final Pattern CITATION = Pattern.compile("\\[(\\d+(?:\\s*,\\s*\\d+)*)]");

	List<ChatEvent.ToolCall> calls() {
		return events.stream().filter(ChatEvent.ToolCall.class::isInstance).map(ChatEvent.ToolCall.class::cast)
				.toList();
	}

	List<String> knowledgeQueries() {
		return calls().stream()
				.filter(call -> call.tool().equals(KnowledgeTools.SEARCH_KNOWLEDGE))
				.map(call -> String.valueOf(call.arguments().get("query")))
				.toList();
	}

	String text() {
		return events.stream().filter(ChatEvent.Token.class::isInstance).map(token -> ((ChatEvent.Token) token)
				.text()).collect(Collectors.joining());
	}

	/// Every source the turn's searches found, by the number the answer cites it by.
	SortedMap<Integer, KnowledgeResult> sources() {
		var numbered = new TreeMap<Integer, KnowledgeResult>();
		events.stream().filter(ChatEvent.Sources.class::isInstance).map(ChatEvent.Sources.class::cast).forEach(
				event -> IntStream.range(0, event.sources().size()).forEach(index -> numbered.put(event.firstNumber()
						+ index, event.sources().get(index))));
		return numbered;
	}

	/// The article ids and ticket references of the sources found, in the order of their numbers.
	List<String> foundSources() {
		return sources().values().stream().map(KnowledgeResult::sourceId).distinct().toList();
	}

	/// The article ids and ticket references of the sources the answer cites, in the order of their numbers; a
	/// number no source has names none.
	List<String> citedSources() {
		var sources = sources();
		return CITATION.matcher(text()).results()
				.flatMap(match -> Stream.of(match.group(1).split(",")))
				.map(number -> Integer.valueOf(number.strip()))
				.distinct()
				.sorted()
				.map(sources::get)
				.filter(Objects::nonNull)
				.map(KnowledgeResult::sourceId)
				.distinct()
				.toList();
	}

	/// Each source as the judge reads it: its number, title, section and date above its text, as the user reads it
	/// beside the answer.
	List<String> judgedSources() {
		return sources().entrySet().stream().map(KnowledgeReply::judged).toList();
	}

	private static String judged(Map.Entry<Integer, KnowledgeResult> numbered) {
		var source = numbered.getValue();
		var title = source.kind() == SourceKind.TICKET ? "Ticket " + source.sourceId() + ": " + source.title()
				: source.title();
		var headings = source.headings().stream().map(heading -> " > " + heading).collect(Collectors.joining());
		var resolution = source.resolution() == null ? "" : "\n\nResolution: " + source.resolution();
		return "[" + numbered.getKey() + "] " + title + headings + " (updated " + source.updatedOn() + ")\n"
				+ source.text() + resolution;
	}

}
