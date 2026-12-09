package app.retrofit.knowledge;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import io.swagger.v3.oas.annotations.media.Schema;

/// A chunk a search found, as a reader sees it: without its distance, because no page shows a score, but with the band
/// it falls in (knowledge ADR 0011). Public because the chat sends the chunks its tool found as these, beside the
/// answer (knowledge ADR 0005).
public record KnowledgeResult(@Schema(requiredMode = REQUIRED) UUID chunkId,
		@Schema(requiredMode = REQUIRED) SourceKind kind,
		@Schema(requiredMode = REQUIRED, description = "An article's id, or a ticket's reference number",
				example = "billing-and-plans") String sourceId,
		@Schema(requiredMode = REQUIRED, description = "The article's title or the ticket's title") String title,
		@Schema(requiredMode = REQUIRED, description = "The headings above an article's section, outermost first, "
				+ "such as [\"Changing the plan\", \"Downgrading\"]; empty for an article's introduction and a ticket")
		List<String> headings,
		@Schema(requiredMode = REQUIRED, nullable = true, description = "null for a ticket")
		@Nullable String collection,
		@Schema(requiredMode = REQUIRED) LocalDate updatedOn,
		@Schema(requiredMode = REQUIRED) KnowledgeVisibility visibility,
		@Schema(requiredMode = REQUIRED, nullable = true, description = "Set exactly when the visibility is "
				+ "ORGANIZATION") @Nullable UUID organizationId,
		@Schema(requiredMode = REQUIRED, description = "The chunk's text, in Markdown: a section of an article, a "
				+ "ticket's description") String text,
		@Schema(requiredMode = REQUIRED, nullable = true, description = "A ticket's resolution, in Markdown; set "
				+ "exactly when the kind is TICKET") @Nullable String resolution,
		@Schema(requiredMode = REQUIRED, description = "CLOSE within the search's close distance of the query, LOOSE "
				+ "beyond it") KnowledgeMatch match) {

	public KnowledgeResult {
		headings = List.copyOf(headings);
	}

	public static KnowledgeResult of(KnowledgeChunk chunk) {
		return new KnowledgeResult(chunk.id(), chunk.sourceKind(), chunk.sourceId(), chunk.title(), chunk.headings(),
				chunk.collection(), chunk.updatedOn(), chunk.visibility().kind(), chunk.visibility().organizationId(),
				chunk.text(), chunk.resolution(), chunk.match());
	}

}
