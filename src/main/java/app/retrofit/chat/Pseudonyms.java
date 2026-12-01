package app.retrofit.chat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/// The placeholders of one conversation, such as `<PERSON_1>`: one value has one placeholder in every turn, so the
/// model can tell two people apart and follow one through the conversation (chat ADR 0009).
///
/// A placeholder of a person stands for the person, not for their name: a person known by id has a placeholder of
/// their own, so two people with one name have two. A tool result gives a person by id, and so does the
/// [PeopleDirectory] for a full name that one person has. A name read in a free text is the one person the
/// conversation knows by it; a name it knows nobody by is the one person the directory gives for it, so a name the
/// user types before any tool result is the person a result gives later. A name that several people share, known
/// ones or those of the directory, is a value like any other: its placeholder stands for the name alone.
final class Pseudonyms {

	/// A placeholder as a model may write it: Markdown lets it escape the underscores, as in `<PERSON\_1>`.
	private static final Pattern PLACEHOLDER = Pattern.compile("<[A-Z]+(\\\\?_[A-Z]+)*\\\\?_\\d+>");

	/// The end of a text that may be the start of a placeholder whose end has not arrived yet.
	private static final Pattern UNFINISHED = Pattern.compile("<[A-Z_0-9\\\\]*$");

	/// The type of a text that looks like a placeholder, which gets one such as `<PLACEHOLDER_1>`.
	private static final String LOOKALIKE = "PLACEHOLDER";

	private static final String PERSON = "PERSON";

	private final Map<String, String> placeholders = new HashMap<>();

	private final Map<String, String> values = new HashMap<>();

	private final Map<String, Integer> numbers = new HashMap<>();

	/// The placeholder of each person known by id.
	private final Map<UUID, String> people = new HashMap<>();

	private final Map<String, UUID> personBehind = new HashMap<>();

	/// The people known by id, by their name.
	private final Map<String, Set<UUID>> peopleNamed = new HashMap<>();

	/// A value of one type and where the text writes it, `end` exclusive.
	private record Span(String type, String value, int start, int end) {
	}

	/// The text with each name the directory finds replaced by its placeholder, and every value this conversation has
	/// a placeholder for too, wherever it stands as a whole word. Of spans that overlap, the one that starts first is
	/// kept, and the longer one of two that start together.
	///
	/// A text that only looks like a placeholder, such as `<PERSON_1>` in a pasted log, is a value of its own too, of
	/// the type [#LOOKALIKE], so [#restore] gives the user that text back, never the value of the conversation's own
	/// `<PERSON_1>`.
	synchronized String pseudonymize(String text, PeopleDirectory directory) {
		var all = new ArrayList<Span>();
		directory.find(text).forEach(match -> all.add(new Span(PERSON, match.name(), match.start(), match.end())));
		all.addAll(knownValues(text));
		all.addAll(lookalikes(text));
		return replaced(text, all, directory);
	}

	/// The text with nothing replaced but what looks like a placeholder, as [#pseudonymize] replaces it: for a
	/// question that protects no personal data (chat ADR 0018), where [#restore] still has to tell the conversation's
	/// placeholders from a text the model only read.
	synchronized String pseudonymizeLookalikes(String text) {
		return replaced(text, lookalikes(text), PeopleDirectory.EMPTY);
	}

	private static List<Span> lookalikes(String text) {
		return PLACEHOLDER.matcher(text).results()
				.map(match -> new Span(LOOKALIKE, match.group(), match.start(), match.end()))
				.toList();
	}

	private String replaced(String text, List<Span> spans, PeopleDirectory directory) {
		var ordered = spans.stream()
				.sorted(Comparator.comparingInt(Span::start)
						.thenComparing(Comparator.comparingInt((Span span) -> span.end()).reversed()))
				.toList();
		var result = new StringBuilder();
		var position = 0;
		for (var span : ordered) {
			if (span.start() < position || span.value().isBlank()) {
				continue;
			}
			result.append(text, position, span.start()).append(placeholder(span.type(), span.value(), directory));
			position = span.end();
		}
		return result.append(text, position, text.length()).toString();
	}

	/// The text with each placeholder of this conversation replaced by its value. A placeholder the conversation never
	/// gave out stays as it is.
	synchronized String restore(String text) {
		return PLACEHOLDER.matcher(text).replaceAll(match -> Matcher.quoteReplacement(
				values.getOrDefault(match.group().replace("\\_", "_"), match.group())));
	}

	/// The placeholder of the person `id`, whom a tool result names `name`: their own, whoever else has the name.
	/// [#restore] gives the user the name.
	synchronized String person(UUID id, String name) {
		return people.computeIfAbsent(id, _ -> {
			var placeholder = next(PERSON, name);
			personBehind.put(placeholder, id);
			// A blank name as a known value would match the gaps between words, and an empty one would never stop.
			if (!name.isBlank()) {
				peopleNamed.computeIfAbsent(name, _ -> new HashSet<>()).add(id);
			}
			return placeholder;
		});
	}

	/// Makes `name`, which a tool result gives without an id, a person's: the one person known by that name or, when
	/// nobody is, the one person of the directory who has it, or a placeholder of the name alone. A blank name gets
	/// none, as in [#person].
	synchronized void personNamed(String name, PeopleDirectory directory) {
		if (!name.isBlank()) {
			placeholder(PERSON, name, directory);
		}
	}

	/// The person `text` stands for when it is the placeholder of one known by id, and `null` for any other text: a
	/// name, or the placeholder of a name alone.
	synchronized @Nullable UUID personBehind(String text) {
		return personBehind.get(text.replace("\\_", "_"));
	}

	private List<Span> knownValues(String text) {
		var found = new ArrayList<Span>();
		var known = new HashMap<String, String>();
		peopleNamed.keySet().forEach(name -> known.put(name, PERSON));
		placeholders.forEach((value, placeholder) -> known.put(value, type(placeholder)));
		known.forEach((value, type) -> {
			for (var start = text.indexOf(value); start >= 0; start = text.indexOf(value, start + 1)) {
				var end = start + value.length();
				if (!wordCharacterAt(text, start - 1) && !wordCharacterAt(text, end)) {
					found.add(new Span(type, value, start, end));
				}
			}
		});
		return found;
	}

	private static boolean wordCharacterAt(String text, int index) {
		return index >= 0 && index < text.length() && Character.isLetterOrDigit(text.charAt(index));
	}

	/// `PERSON` of `<PERSON_1>`.
	private static String type(String placeholder) {
		return placeholder.substring(1, placeholder.lastIndexOf('_'));
	}

	/// Where a placeholder the text ends with, unfinished, starts, looking from `from` on: the text's length when it
	/// ends with none.
	static int unfinishedPlaceholderStart(CharSequence text, int from) {
		var matcher = UNFINISHED.matcher(text).region(from, text.length());
		return matcher.find() ? matcher.start() : text.length();
	}

	/// The placeholder of a value read in a text. What the conversation knows comes first: the one person's it knows
	/// by that name. The directory decides only a name the conversation knows nobody by: the one person's who has it
	/// there. Any other value has a placeholder of its own, which no person stands behind.
	private String placeholder(String type, String value, PeopleDirectory directory) {
		var named = peopleNamed.getOrDefault(value, Set.of());
		if (named.size() == 1) {
			return people.get(named.iterator().next());
		}
		var only = named.isEmpty() && type.equals(PERSON) ? directory.onlyPersonNamed(value) : null;
		return only != null ? person(only, value) : placeholders.computeIfAbsent(value, _ -> next(type, value));
	}

	private String next(String type, String value) {
		var placeholder = "<" + type + "_" + numbers.merge(type, 1, Integer::sum) + ">";
		values.put(placeholder, value);
		return placeholder;
	}

}
