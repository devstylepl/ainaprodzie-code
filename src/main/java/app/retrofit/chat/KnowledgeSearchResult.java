package app.retrofit.chat;

import java.time.LocalDate;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import app.retrofit.knowledge.KnowledgeChunk;
import app.retrofit.knowledge.SourceKind;

/// What `searchKnowledge` returns to the model: the sources it found, numbered for citing, a sentence saying that
/// nothing relevant was found, so the model is told so rather than handed an empty list (knowledge ADR 0006), or one
/// asking it to search again when its query was blank.
sealed interface KnowledgeSearchResult {

	record Sources(List<Source> sources) implements KnowledgeSearchResult {
	}

	record NothingFound(String message) implements KnowledgeSearchResult {
	}

	record BlankQuery(String message) implements KnowledgeSearchResult {
	}

	/// One source as the model reads it: an article's section, or a resolved ticket with its `ticket` reference, with
	/// the day it was last `updated`, by which the model prefers the newer of two sources that disagree.
	@JsonInclude(JsonInclude.Include.NON_NULL)
	record Source(int number, @Nullable String ticket, String title, @Nullable String section,
			@Nullable String collection, LocalDate updated, String text) {

		static Source of(int number, KnowledgeChunk chunk) {
			var ticket = chunk.sourceKind() == SourceKind.TICKET ? chunk.sourceId() : null;
			return new Source(number, ticket, chunk.title(), chunk.headingPath(), chunk.collection(),
					chunk.updatedOn(), chunk.markdown());
		}

	}

}
