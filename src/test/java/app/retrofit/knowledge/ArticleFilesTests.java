package app.retrofit.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import app.retrofit.knowledge.Source.Section;

/// Reading article files into sources: front matter, validation and the split at headings (knowledge ADR 0003).
class ArticleFilesTests {

	private static final UUID ACME = UUID.fromString("00000000-0000-0000-0000-0000000b0001");

	@TempDir
	Path folder;

	@Test
	void anArticleIsSplitAtItsHeadingsAndEachSectionIsEmbeddedUnderItsPath() throws IOException {
		write("billing.md", """
				---
				id: billing
				title: Billing
				collection: Product documentation
				visibility: PUBLIC
				updated: 2026-09-01
				---
				Plans and invoices.

				## Changing the plan

				Owners change the plan.

				### Downgrading

				A downgrade starts at renewal.

				## Invoices

				PDF invoices, last 24 months.
				""");

		var article = read().getFirst();

		assertThat(article.supersedes()).isNull();
		var source = article.source();
		assertThat(source.kind()).isEqualTo(SourceKind.ARTICLE);
		assertThat(source.id()).isEqualTo("billing");
		assertThat(source.title()).isEqualTo("Billing");
		assertThat(source.collection()).isEqualTo("Product documentation");
		assertThat(source.visibility()).isEqualTo(new Visibility.Public());
		assertThat(source.updatedOn()).isEqualTo(LocalDate.of(2026, 9, 1));
		assertThat(source.sections()).containsExactly(
				new Section(List.of(), "Plans and invoices."),
				new Section(List.of("Changing the plan"), "Owners change the plan."),
				new Section(List.of("Changing the plan", "Downgrading"), "A downgrade starts at renewal."),
				new Section(List.of("Invoices"), "PDF invoices, last 24 months."));
		assertThat(source.embeddingInput(source.sections().get(2)))
				.isEqualTo("Billing > Changing the plan > Downgrading\n\nA downgrade starts at renewal.");
		assertThat(source.embeddingInput(source.sections().get(0))).isEqualTo("Billing\n\nPlans and invoices.");
	}

	@Test
	void aSectionOverAbout400TokensSplitsBetweenParagraphsWithoutOverlap() throws IOException {
		var paragraphs = IntStream.rangeClosed(1, 6)
				.mapToObj(number -> ("Paragraph " + number + " says something. ").repeat(20).strip())
				.toList();
		write("long.md", front("long", "PUBLIC", null) + "## Long\n\n" + String.join("\n\n", paragraphs) + "\n");

		var sections = read().getFirst().source().sections();

		assertThat(sections).hasSizeGreaterThan(1).allSatisfy(section -> assertThat(section.headings()).containsExactly("Long"));
		assertThat(sections.stream().map(Section::text).collect(Collectors.joining("\n\n")))
				.isEqualTo(String.join("\n\n", paragraphs));
	}

	@Test
	void headingsInsideACodeBlockDoNotSplitTheSection() throws IOException {
		write("code.md", front("code", "PUBLIC", null) + """
				## Script

				```
				# not a heading
				```
				""");

		assertThat(read().getFirst().source().sections())
				.containsExactly(new Section(List.of("Script"), "```\n# not a heading\n```"));
	}

	@Test
	void aTildeFenceAlsoKeepsItsHeadingsOutOfTheSplit() throws IOException {
		write("code.md", front("code", "PUBLIC", null) + """
				## Script

				~~~
				# not a heading
				```
				# still not a heading
				~~~
				""");

		assertThat(read().getFirst().source().sections()).containsExactly(
				new Section(List.of("Script"), "~~~\n# not a heading\n```\n# still not a heading\n~~~"));
	}

	@Test
	void aHeadingKeepsAHashOfItsTextAndDropsOnlyItsClosingSequence() throws IOException {
		write("languages.md", front("languages", "PUBLIC", null) + """
				## Using C#

				Text one.

				## Limits ##

				Text two.
				""");

		assertThat(read().getFirst().source().sections()).containsExactly(new Section(List.of("Using C#"), "Text one."),
				new Section(List.of("Limits"), "Text two."));
	}

	@Test
	void aHeadingThatNamesAMenuPathStaysOneHeading() throws IOException {
		write("settings.md", front("settings", "PUBLIC", null) + """
				## Settings > Billing

				Text one.

				### Invoices

				Text two.
				""");

		assertThat(read().getFirst().source().sections()).containsExactly(
				new Section(List.of("Settings > Billing"), "Text one."),
				new Section(List.of("Settings > Billing", "Invoices"), "Text two."));
	}

	@Test
	void anOrganizationArticleBelongsToTheOrganizationItNames() throws IOException {
		write("sla.md", front("sla-acme", "ORGANIZATION", "Acme Corp") + "Four hours.\n");

		assertThat(read().getFirst().source().visibility()).isEqualTo(new Visibility.Organization(ACME));
	}

	@Test
	void aSupersedingArticleNamesTheArticleItReplaces() throws IOException {
		write("new.md", front("api-limits", "PUBLIC", null).replace("---\n\n", "supersedes: api-limits-2025\n---\n\n")
				+ "600 requests per minute.\n");

		assertThat(read().getFirst().supersedes()).isEqualTo("api-limits-2025");
	}

	@Test
	void anArticleThatCannotBeReadIsSkippedAndTheOthersStay() throws IOException {
		write("valid.md", front("valid", "INTERNAL", null) + "Fine.\n");
		write("unknown-organization.md", front("unknown-organization", "ORGANIZATION", "Umbrella") + "Text.\n");
		write("unknown-visibility.md", front("unknown-visibility", "SECRET", null) + "Text.\n");
		write("public-with-organization.md", front("public-with-organization", "PUBLIC", "Acme Corp") + "Text.\n");
		write("organization-without-one.md", front("organization-without-one", "ORGANIZATION", null) + "Text.\n");
		write("unknown-key.md", front("unknown-key", "PUBLIC", null).replace("---\n\n", "supersede: valid\n---\n\n")
				+ "Text.\n");
		write("missing-title.md", front("missing-title", "PUBLIC", null).replace("title: A title\n", "") + "Text.\n");
		write("no-front-matter.md", "Just text.\n");
		write("no-text.md", front("no-text", "PUBLIC", null) + "\n");

		assertThat(read()).extracting(article -> article.source().id()).containsExactly("valid");
	}

	@Test
	void twoArticlesWithOneIdAreBothSkipped() throws IOException {
		write("first.md", front("same", "PUBLIC", null) + "One.\n");
		write("second.md", front("same", "INTERNAL", null) + "Two.\n");
		write("other.md", front("other", "PUBLIC", null) + "Three.\n");

		assertThat(read()).extracting(article -> article.source().id()).containsExactly("other");
	}

	private List<ArticleFiles.Article> read() {
		return new ArticleFiles("file:" + folder + "/*.md").read(Map.of("Acme Corp", ACME));
	}

	private static String front(String id, String visibility, @Nullable String organization) {
		return """
				---
				id: %s
				title: A title
				collection: FAQ
				visibility: %s
				%supdated: 2026-10-01
				---

				""".formatted(id, visibility, organization == null ? "" : "organization: " + organization + "\n");
	}

	private void write(String name, String content) throws IOException {
		Files.writeString(folder.resolve(name), content);
	}

}
