package app.retrofit.chat;

import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.stream.Collectors;

/// Resolves a name the model passes to one of the things the user may see, for the read and the write tools alike:
/// the server never picks one of several matches.
final class VisibleNames {

	private VisibleNames() {
	}

	/// A single exact match ignoring case first, then a single match containing the name. Several matches, or none
	/// among the names the user may see, are listed for the model to ask the user which one they mean.
	static <T> T resolve(String kind, String name, List<T> visible, Function<T, String> nameOf) {
		var matches = matches(name, visible, nameOf);
		if (matches.size() == 1) {
			return matches.getFirst();
		}
		if (matches.size() > 1) {
			throw new UnresolvedCriterion("'" + name + "' matches several " + kind + "s you can see: "
					+ names(matches, nameOf) + ". Ask the user which one.");
		}
		if (visible.isEmpty()) {
			throw new UnresolvedCriterion("No " + kind + " named '" + name + "': you can see no " + kind + "s.");
		}
		throw new UnresolvedCriterion("No " + kind + " named '" + name + "' among those you can see: "
				+ names(visible, nameOf) + ". Ask the user which one they mean.");
	}

	/// The items named exactly `name` ignoring case or, when there are none, those whose name contains it.
	static <T> List<T> matches(String name, List<T> visible, Function<T, String> nameOf) {
		var wanted = name.strip().toLowerCase(Locale.ROOT);
		var exact = visible.stream().filter(item -> nameOf.apply(item).toLowerCase(Locale.ROOT).equals(wanted))
				.toList();
		return exact.isEmpty()
				? visible.stream().filter(item -> nameOf.apply(item).toLowerCase(Locale.ROOT).contains(wanted)).toList()
				: exact;
	}

	private static <T> String names(List<T> items, Function<T, String> nameOf) {
		return items.stream().map(nameOf).collect(Collectors.joining(", "));
	}

}
