package app.retrofit.knowledge;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import org.jspecify.annotations.Nullable;

/// An article or a resolved ticket, cut into the sections that become its chunks (knowledge ADR 0003). An article's
/// id is its front matter's `id`, a ticket's its reference number.
record Source(SourceKind kind, String id, Visibility visibility, String title, @Nullable String collection,
		LocalDate updatedOn, List<Section> sections) {

	Source {
		sections = List.copyOf(sections);
	}

	/// The text a section is embedded as: the source's title and the section's heading path ("Billing > Invoices"),
	/// so a section that never repeats its topic is still found by it, then the section's [#markdown].
	String embeddingInput(Section section) {
		var path = headingPath(section.headings());
		return (path == null ? title : title + " > " + path) + "\n\n" + markdown(section.text(), section.resolution());
	}

	/// Changes whenever anything stored with the source's chunks changes, the [MaskedEmbedding#version()] that embeds
	/// them included, so a new model or a new masking re-embeds every source (knowledge ADR 0004).
	String contentHash(String embeddingVersion) {
		var fields = new ArrayList<String>(List.of(embeddingVersion, kind.name(), id, visibility.toString(), title,
				String.valueOf(collection), updatedOn.toString()));
		for (var section : sections) {
			fields.add(String.valueOf(section.headings().size()));
			fields.addAll(section.headings());
			fields.add(section.text());
			fields.add(String.valueOf(section.resolution()));
		}
		try {
			var digest = MessageDigest.getInstance("SHA-256")
					.digest(String.join("\u0000", fields).getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("Every Java platform provides SHA-256", ex);
		}
	}

	Source withVisibility(Visibility visibility) {
		return new Source(kind, id, visibility, title, collection, updatedOn, sections);
	}

	/// The headings as one line, outermost first ("Changing the plan > Downgrading"), `null` when there are none.
	static @Nullable String headingPath(List<String> headings) {
		return headings.isEmpty() ? null : String.join(" > ", headings);
	}

	/// A section as one Markdown text, as it is embedded and as the model reads it: a ticket's description, then its
	/// resolution after a blank line and `Resolution: `.
	static String markdown(String text, @Nullable String resolution) {
		return resolution == null ? text : text + "\n\nResolution: " + resolution;
	}

	/// One chunk's worth of a source: `headings` are the headings above it, outermost first, none for the text before
	/// the first heading and for a ticket; `resolution` is set exactly for a ticket, whose `text` is its description.
	record Section(List<String> headings, String text, @Nullable String resolution) {

		Section {
			headings = List.copyOf(headings);
		}

		/// A section of an article.
		Section(List<String> headings, String text) {
			this(headings, text, null);
		}

	}

}
