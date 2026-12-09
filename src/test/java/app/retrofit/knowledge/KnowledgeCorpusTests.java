package app.retrofit.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import app.retrofit.knowledge.Source.Section;

/// The app's own articles in `src/main/resources/knowledge`, which a person edits by hand and the evaluations depend
/// on (knowledge ADR 0007): every file is read, and the deliberate gaps of the demo corpus stay in place.
class KnowledgeCorpusTests {

	/// The demo organizations of `db/seed/demo-data.sql`, which the SLA addenda name.
	private static final Map<String, UUID> SEEDED_ORGANIZATIONS = Map.of(
			"Acme Corp", UUID.fromString("00000000-0000-0000-0000-0000000b0001"),
			"Globex", UUID.fromString("00000000-0000-0000-0000-0000000b0002"),
			"Initech", UUID.fromString("00000000-0000-0000-0000-0000000b0003"));

	private final List<ArticleFiles.Article> articles = new ArticleFiles(ArticleFiles.CORPUS)
			.read(SEEDED_ORGANIZATIONS);

	@Test
	void everyArticleFileIsRead() throws IOException {
		var files = new PathMatchingResourcePatternResolver().getResources(ArticleFiles.CORPUS);

		assertThat(articles).hasSize(files.length).hasSizeBetween(12, 15);
	}

	@Test
	void theCorpusHasEveryVisibility() {
		assertThat(articles).extracting(article -> article.source().visibility())
				.contains(new Visibility.Public(), new Visibility.Internal(),
						new Visibility.Organization(SEEDED_ORGANIZATIONS.get("Acme Corp")),
						new Visibility.Organization(SEEDED_ORGANIZATIONS.get("Globex")));
	}

	@Test
	void theNewApiLimitsArticleSupersedesTheOldOne() {
		var ids = articles.stream().map(article -> article.source().id()).toList();

		assertThat(articles).filteredOn(article -> article.supersedes() != null)
				.extracting(article -> article.source().id(), ArticleFiles.Article::supersedes)
				.containsExactly(tuple("api-limits", "api-limits-2025"));
		assertThat(ids).contains("api-limits-2025");
	}

	/// The answer evaluation asks about using the mobile apps offline and expects "I don't know" and the offer of a
	/// ticket (knowledge ADR 0006), so no article may answer it.
	@Test
	void noArticleCoversTheMissingTopic() {
		assertThat(articles).flatExtracting(article -> article.source().sections())
				.extracting(Section::text)
				.noneMatch(text -> text.toLowerCase().contains("offline") || text.toLowerCase().contains("mobile"));
	}

}
