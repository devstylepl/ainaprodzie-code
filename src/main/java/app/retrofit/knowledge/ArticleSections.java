package app.retrofit.knowledge;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.springframework.ai.tokenizer.JTokkitTokenCountEstimator;
import org.springframework.ai.tokenizer.TokenCountEstimator;

import app.retrofit.knowledge.Source.Section;

/// Splits an article's Markdown at its headings, one section per heading, and a section longer than [#MAX_TOKENS]
/// again between paragraphs, without overlap (knowledge ADR 0003).
final class ArticleSections {

	private static final int MAX_TOKENS = 400;

	/// An ATX heading; a closing run of `#` counts only after a space, so the text "C#" keeps its hash.
	private static final Pattern HEADING = Pattern.compile("^(#{1,6})\\s+(.+?)(?:\\s+#+)?\\s*$");

	private static final Pattern PARAGRAPH_BREAK = Pattern.compile("\\n\\s*\\n");

	private static final TokenCountEstimator TOKENS = new JTokkitTokenCountEstimator();

	private ArticleSections() {
	}

	static List<Section> split(String markdown) {
		var sections = new ArrayList<Section>();
		var headings = new ArrayDeque<Heading>();
		var lines = new ArrayList<String>();
		// The fence that opened the code block the line is in, if any: only the same fence closes it.
		String fence = null;
		for (var line : markdown.lines().toList()) {
			var stripped = line.strip();
			var lineFence = stripped.startsWith("```") ? "```" : stripped.startsWith("~~~") ? "~~~" : null;
			var opensOrCloses = lineFence != null && (fence == null || fence.equals(lineFence));
			if (opensOrCloses) {
				fence = fence == null ? lineFence : null;
			}
			var heading = fence != null || opensOrCloses ? null : heading(line);
			if (heading == null) {
				lines.add(line);
				continue;
			}
			addSection(sections, path(headings), lines);
			while (!headings.isEmpty() && headings.peekLast().level() >= heading.level()) {
				headings.removeLast();
			}
			headings.addLast(heading);
		}
		addSection(sections, path(headings), lines);
		return sections;
	}

	private static @Nullable Heading heading(String line) {
		var matcher = HEADING.matcher(line);
		return matcher.matches() ? new Heading(matcher.group(1).length(), matcher.group(2)) : null;
	}

	private static List<String> path(Deque<Heading> headings) {
		return headings.stream().map(Heading::text).toList();
	}

	/// Adds the text gathered under `headings`, if any, in as few pieces as fit [#MAX_TOKENS] each; a single paragraph
	/// over the limit stays whole.
	private static void addSection(List<Section> sections, List<String> headings, List<String> lines) {
		var text = String.join("\n", lines).strip();
		lines.clear();
		if (text.isEmpty()) {
			return;
		}
		var piece = new StringBuilder();
		for (var paragraph : PARAGRAPH_BREAK.split(text)) {
			var candidate = piece.isEmpty() ? paragraph : piece + "\n\n" + paragraph;
			if (!piece.isEmpty() && TOKENS.estimate(candidate) > MAX_TOKENS) {
				sections.add(new Section(headings, piece.toString()));
				piece.setLength(0);
				piece.append(paragraph);
			}
			else {
				piece.setLength(0);
				piece.append(candidate);
			}
		}
		sections.add(new Section(headings, piece.toString()));
	}

	private record Heading(int level, String text) {
	}

}
