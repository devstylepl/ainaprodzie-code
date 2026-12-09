package app.retrofit.knowledge;

import static app.retrofit.organization.CallerLookup.callerId;
import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import app.retrofit.organization.CallerLookup;
import app.retrofit.platform.FieldError;
import app.retrofit.platform.ProblemException;
import app.retrofit.platform.Validations;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/// The knowledge pages' API: a search and an article, both for the signed-in caller's audience (knowledge ADR 0001).
@RestController
@RequestMapping("/api/knowledge")
@Tag(name = "knowledge", description = "The knowledge base: articles and the resolutions of resolved and closed "
		+ "tickets. Support staff read all of it, a customer the public part and their organization's.")
class KnowledgeController {

	private static final int MAX_QUERY_LENGTH = 1000;

	record KnowledgeArticle(@Schema(requiredMode = REQUIRED) String id,
			@Schema(requiredMode = REQUIRED) String title,
			@Schema(requiredMode = REQUIRED) String collection,
			@Schema(requiredMode = REQUIRED) LocalDate updatedOn,
			@Schema(requiredMode = REQUIRED) KnowledgeVisibility visibility,
			@Schema(requiredMode = REQUIRED, nullable = true, description = "Set exactly when the visibility is "
					+ "ORGANIZATION") @Nullable UUID organizationId,
			@Schema(requiredMode = REQUIRED, description = "In order; a long section comes as consecutive sections "
					+ "under one heading") List<ArticleSection> sections) {
	}

	record ArticleSection(
			@Schema(requiredMode = REQUIRED, description = "The headings above the section, outermost first, such as "
					+ "[\"Changing the plan\", \"Downgrading\"]; empty for the introduction") List<String> headings,
			@Schema(requiredMode = REQUIRED, description = "In Markdown") String text) {
	}

	private final CallerLookup callers;

	private final KnowledgeSearch search;

	private final KnowledgeChunks chunks;

	KnowledgeController(CallerLookup callers, KnowledgeSearch search, KnowledgeChunks chunks) {
		this.callers = callers;
		this.search = search;
		this.chunks = chunks;
	}

	@Operation(summary = "The chunks nearest to a query that the signed-in user may read, nearest first: at most "
			+ "five, and none when nothing is close enough")
	@ApiResponse(responseCode = "200", description = "The chunks, possibly none")
	@ApiResponse(responseCode = "401", description = "Problem type slug: auth/unauthenticated",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "422", description = "Problem type slug: validation (errors[].code field.required "
			+ "or field.too-long: over " + MAX_QUERY_LENGTH + " characters)",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "503", description = "Problem type slug: knowledge/unavailable (Presidio or the "
			+ "embedding model cannot be reached)",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@GetMapping("/search")
	List<KnowledgeResult> searchKnowledge(Authentication authentication,
			@RequestParam(required = false) @Nullable String query) {
		var text = requireQuery(query);
		var audience = Audience.of(callers.current(callerId(authentication)));
		try {
			return search.search(text, audience).stream().map(KnowledgeResult::of).toList();
		}
		catch (KnowledgeUnavailable ex) {
			throw unavailable(ex);
		}
	}

	@Operation(summary = "One article the signed-in user may read")
	@ApiResponse(responseCode = "200", description = "The article")
	@ApiResponse(responseCode = "401", description = "Problem type slug: auth/unauthenticated",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "Problem type slug: knowledge/article-not-found (identical "
			+ "body for an unknown id and for an article the user may not read)",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@GetMapping("/articles/{id}")
	KnowledgeArticle getArticle(Authentication authentication, @PathVariable String id) {
		var audience = Audience.of(callers.current(callerId(authentication)));
		return chunks.article(id, audience)
				.map(article -> new KnowledgeArticle(article.id(), article.title(), article.collection(),
						article.updatedOn(), article.visibility().kind(), article.visibility().organizationId(),
						article.sections().stream()
								.map(section -> new ArticleSection(section.headings(), section.text()))
								.toList()))
				.orElseThrow(() -> ProblemException.notFound("knowledge/article-not-found", "Article not found",
						"The article was not found."));
	}

	private static String requireQuery(@Nullable String query) {
		var errors = new ArrayList<FieldError>();
		if (query == null || query.isBlank()) {
			errors.add(new FieldError("query", "field.required", "Must not be blank."));
		}
		else if (query.length() > MAX_QUERY_LENGTH) {
			errors.add(new FieldError("query", "field.too-long",
					"Must be at most " + MAX_QUERY_LENGTH + " characters."));
		}
		Validations.throwIfInvalid(errors);
		return query.strip();
	}

	/// The knowledge base's own 503: no other part of the app depends on a service that can be down this way. The
	/// cause stays in the exception and out of the body.
	private static ErrorResponseException unavailable(KnowledgeUnavailable cause) {
		return new ErrorResponseException(HttpStatus.SERVICE_UNAVAILABLE,
				ProblemException.problemDetail(HttpStatus.SERVICE_UNAVAILABLE, "knowledge/unavailable",
						"Knowledge base unavailable", "The knowledge base cannot be searched right now.", List.of()),
				cause);
	}

}
