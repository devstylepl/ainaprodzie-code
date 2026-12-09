package app.retrofit.knowledge;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/// A chunk a search found: one section of an article or a ticket's resolution, with what a source shows beside an
/// answer and its distance to the query. Public because [KnowledgeSearch#search] returns it.
///
/// @param id the same for the same chunk after every re-import (see `KnowledgeChunks.SourceKey#chunkId`)
/// @param sourceId an article's id, or a ticket's reference number such as `RET-1024`
/// @param headings the headings above an article's section, outermost first; none for an article's introduction and
///                 for a ticket
/// @param collection the article's collection, `null` for a ticket
/// @param text the original text, not the masked one that was embedded: a section of an article, a ticket's
///             description
/// @param resolution a ticket's resolution, `null` for an article
/// @param distance the cosine distance between the chunk's and the query's vectors, from 0 (same direction) to 2
/// @param match whether the distance is within the search's close distance
public record KnowledgeChunk(UUID id, SourceKind sourceKind, String sourceId, String title, List<String> headings,
		@Nullable String collection, LocalDate updatedOn, Visibility visibility, String text,
		@Nullable String resolution, double distance, KnowledgeMatch match) {

	public KnowledgeChunk {
		headings = List.copyOf(headings);
	}

	/// The headings as one line ("Changing the plan > Downgrading"), `null` when there are none.
	public @Nullable String headingPath() {
		return Source.headingPath(headings);
	}

	/// The chunk as one Markdown text, as it was embedded and as the model reads it: a ticket's resolution follows its
	/// description.
	public String markdown() {
		return Source.markdown(text, resolution);
	}

}
