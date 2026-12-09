package app.retrofit.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.annotation.Transactional;

import app.retrofit.RandomPortContext;
import app.retrofit.TestOrganizations;
import app.retrofit.organization.OrganizationAccess;
import app.retrofit.personaldata.PersonalDataMasker;
import app.retrofit.personaldata.StubPersonalDataMasker;
import app.retrofit.ticket.TicketQueries;

/// The import's reconciliation of the stored chunks with the articles and resolved tickets (knowledge ADR 0003), with
/// a stubbed embedding model and masker. Each test runs in a transaction that is rolled back, so the chunks it stores
/// never reach another suite.
@Transactional
@ExtendWith(OutputCaptureExtension.class)
class KnowledgeImportTests extends RandomPortContext {

	private static final String MODEL = "test-embedding";

	@Autowired
	OrganizationAccess organizations;

	@Autowired
	TicketQueries tickets;

	@Autowired
	KnowledgeChunks chunks;

	@Autowired
	Clock clock;

	@TempDir
	Path folder;

	final StubEmbeddingModel embeddings = new StubEmbeddingModel();

	final StubPersonalDataMasker masker = new StubPersonalDataMasker();

	KnowledgeImport knowledgeImport;

	UUID organizationId;

	String organizationName;

	@BeforeEach
	void setUp() {
		knowledgeImport = new KnowledgeImport(new ArticleFiles("file:" + folder + "/*.md"), organizations, tickets,
				chunks, new MaskedEmbedding(masker, embeddings, MODEL), clock);
		organizationId = new TestOrganizations(jdbc).createOrganization("Acme-", 240);
		organizationName = jdbc.sql("SELECT name FROM organization WHERE id = :id").param("id", organizationId)
				.query(String.class).single();
	}

	@Test
	void aFirstRunStoresEverySectionOfEveryArticleAndEveryResolvedTicket() throws IOException {
		write("billing", "PUBLIC", null, null, """
				Plans and invoices.

				## Invoices

				PDF invoices for 24 months.
				""");
		write("sla-acme", "ORGANIZATION", organizationName, null, "Four hours.\n");
		var ticket = resolvedTicket("Charged twice", "Two invoices for March.", "Refunded.");

		knowledgeImport.run();

		assertThat(stored("billing")).extracting(StoredChunk::ordinal, StoredChunk::headings, StoredChunk::text,
				StoredChunk::embeddedText).containsExactly(
						tuple(0, List.of(), "Plans and invoices.", "Title of billing\n\nPlans and invoices."),
						tuple(1, List.of("Invoices"), "PDF invoices for 24 months.",
								"Title of billing > Invoices\n\nPDF invoices for 24 months."));
		assertThat(stored("billing")).allSatisfy(chunk -> {
			assertThat(chunk.sourceKind()).isEqualTo("ARTICLE");
			assertThat(chunk.visibility()).isEqualTo("PUBLIC");
			assertThat(chunk.organizationId()).isNull();
			assertThat(chunk.collection()).isEqualTo("FAQ");
			assertThat(chunk.updatedOn()).isEqualTo(LocalDate.of(2026, 10, 1));
			assertThat(chunk.embeddingModel()).isEqualTo(MODEL);
			assertThat(chunk.superseded()).isFalse();
		});
		assertThat(stored("sla-acme")).singleElement().satisfies(chunk -> {
			assertThat(chunk.visibility()).isEqualTo("ORGANIZATION");
			assertThat(chunk.organizationId()).isEqualTo(organizationId);
		});
		assertThat(stored(ticket)).singleElement().satisfies(chunk -> {
			assertThat(chunk.sourceKind()).isEqualTo("TICKET");
			assertThat(chunk.title()).isEqualTo("Charged twice");
			assertThat(chunk.headings()).isEmpty();
			assertThat(chunk.collection()).isNull();
			assertThat(chunk.visibility()).isEqualTo("ORGANIZATION");
			assertThat(chunk.organizationId()).isEqualTo(organizationId);
			assertThat(chunk.text()).isEqualTo("Two invoices for March.");
			assertThat(chunk.resolution()).isEqualTo("Refunded.");
			assertThat(chunk.embeddedText())
					.isEqualTo("Charged twice\n\nTwo invoices for March.\n\nResolution: Refunded.");
		});
		assertThat(embeddings.embedded()).contains("Title of billing > Invoices\n\nPDF invoices for 24 months.");
	}

	@Test
	void aSecondRunEmbedsNothing() throws IOException {
		write("billing", "PUBLIC", null, null, "Plans and invoices.\n");
		resolvedTicket("Charged twice", "Two invoices for March.", "Refunded.");
		knowledgeImport.run();
		embeddings.clear();

		knowledgeImport.run();

		assertThat(embeddings.embedded()).isEmpty();
		assertThat(stored("billing")).hasSize(1);
	}

	@Test
	void aNewMaskingEmbedsEverySourceAgain() throws IOException {
		write("billing", "PUBLIC", null, null, "Plans and invoices.\n");
		knowledgeImport.run();
		embeddings.clear();

		masker.version("with Polish names");
		knowledgeImport.run();

		assertThat(embeddings.embedded()).contains("Title of billing\n\nPlans and invoices.");
	}

	@Test
	void aChangedArticleIsEmbeddedAgainAndARemovedOneIsDeleted() throws IOException {
		write("billing", "PUBLIC", null, null, "## Invoices\n\nPDF invoices for 24 months.\n");
		write("notifications", "PUBLIC", null, null, "Email and in-app.\n");
		knowledgeImport.run();
		embeddings.clear();

		write("billing", "PUBLIC", null, null, "## Invoices\n\nPDF invoices for 36 months.\n\n## Refunds\n\nBy card.\n");
		Files.delete(folder.resolve("notifications.md"));
		knowledgeImport.run();

		assertThat(stored("billing")).extracting(StoredChunk::headings, StoredChunk::text).containsExactly(
				tuple(List.of("Invoices"), "PDF invoices for 36 months."), tuple(List.of("Refunds"), "By card."));
		assertThat(stored("notifications")).isEmpty();
		assertThat(embeddings.embedded()).containsExactly(
				"Title of billing > Invoices\n\nPDF invoices for 36 months.", "Title of billing > Refunds\n\nBy card.");
	}

	@Test
	void aReopenedTicketsChunkIsDeleted() {
		var ticket = resolvedTicket("Charged twice", "Two invoices for March.", "Refunded.");
		knowledgeImport.run();
		assertThat(stored(ticket)).hasSize(1);

		jdbc.sql("UPDATE ticket SET status = 'IN_PROGRESS', updated_at = now() WHERE number = :number")
				.param("number", Long.parseLong(ticket.substring("RET-".length())))
				.update();
		knowledgeImport.run();

		assertThat(stored(ticket)).isEmpty();
	}

	@Test
	void aNewVisibilityIsStoredWhileTheModelIsDown() throws IOException {
		write("sla", "PUBLIC", null, null, "Four hours.\n");
		knowledgeImport.run();

		write("sla", "ORGANIZATION", organizationName, null, "Four hours.\n");
		embeddings.failing(true);
		knowledgeImport.run();

		assertThat(stored("sla")).singleElement().satisfies(chunk -> {
			assertThat(chunk.visibility()).isEqualTo("ORGANIZATION");
			assertThat(chunk.organizationId()).isEqualTo(organizationId);
		});
	}

	@Test
	void aStoredNewVisibilityIsNotEmbeddedAgainOnTheNextRun() throws IOException {
		write("sla", "PUBLIC", null, null, "Four hours.\n");
		knowledgeImport.run();

		write("sla", "ORGANIZATION", organizationName, null, "Four hours.\n");
		embeddings.failing(true);
		knowledgeImport.run();
		embeddings.failing(false);
		embeddings.clear();
		knowledgeImport.run();

		assertThat(embeddings.embedded()).isEmpty();
		assertThat(stored("sla")).singleElement().extracting(StoredChunk::visibility).isEqualTo("ORGANIZATION");
	}

	@Test
	void aNewVisibilityIsStoredForATextTheModelRefuses() throws IOException {
		write("sla", "ORGANIZATION", organizationName, null, "Four hours.\n");
		knowledgeImport.run();

		write("sla", "INTERNAL", null, null, "Four hours.\n");
		embeddings.rejecting("Four hours");
		knowledgeImport.run();

		assertThat(stored("sla")).singleElement().satisfies(chunk -> {
			assertThat(chunk.visibility()).isEqualTo("INTERNAL");
			assertThat(chunk.organizationId()).isNull();
		});
	}

	@Test
	void anArticleWhoseVisibilityAndTextChangedIsNotFoundUntilItIsEmbeddedAgain() throws IOException {
		write("sla", "PUBLIC", null, null, "Four hours.\n");
		knowledgeImport.run();

		write("sla", "INTERNAL", null, null, "Two hours.\n");
		embeddings.failing(true);
		knowledgeImport.run();

		assertThat(stored("sla")).isEmpty();

		embeddings.failing(false);
		knowledgeImport.run();

		assertThat(stored("sla")).singleElement().satisfies(chunk -> {
			assertThat(chunk.visibility()).isEqualTo("INTERNAL");
			assertThat(chunk.text()).isEqualTo("Two hours.");
		});
	}

	@Test
	void anArticleThatAnotherSupersedesIsFlaggedUntilTheOtherGoes() throws IOException {
		write("api-limits-2025", "PUBLIC", null, null, "300 requests per minute.\n");
		write("api-limits", "PUBLIC", null, "api-limits-2025", "600 requests per minute.\n");

		knowledgeImport.run();

		assertThat(stored("api-limits-2025")).singleElement().extracting(StoredChunk::superseded).isEqualTo(true);
		assertThat(stored("api-limits")).singleElement().extracting(StoredChunk::superseded).isEqualTo(false);

		Files.delete(folder.resolve("api-limits.md"));
		knowledgeImport.run();

		assertThat(stored("api-limits-2025")).singleElement().extracting(StoredChunk::superseded).isEqualTo(false);
	}

	@Test
	void anArticleIsFlaggedOnlyOnceTheArticleThatSupersedesItIsStored() throws IOException {
		write("api-limits-2025", "PUBLIC", null, null, "300 requests per minute.\n");
		knowledgeImport.run();

		write("api-limits", "PUBLIC", null, "api-limits-2025", "600 requests per minute.\n");
		embeddings.failing(true);
		knowledgeImport.run();

		assertThat(stored("api-limits-2025")).singleElement().extracting(StoredChunk::superseded).isEqualTo(false);

		embeddings.failing(false);
		knowledgeImport.run();

		assertThat(stored("api-limits-2025")).singleElement().extracting(StoredChunk::superseded).isEqualTo(true);
	}

	@Test
	void aSupersededArticleEmbeddedAgainIsNeverFoundInTheMeantime() throws IOException {
		write("api-limits-2025", "PUBLIC", null, null, "300 requests per minute.\n");
		write("api-limits", "PUBLIC", null, "api-limits-2025", "600 requests per minute.\n");
		knowledgeImport.run();

		write("api-limits-2025", "PUBLIC", null, null, "300 requests per minute, 10 per second.\n");
		write("billing", "PUBLIC", null, null, "Plans and invoices.\n");
		var flags = new ArrayList<Boolean>();
		embeddings.beforeEach(() -> flags.add(stored("api-limits-2025").getFirst().superseded()));
		knowledgeImport.run();

		assertThat(flags).as("the flag before api-limits-2025 and before billing are embedded").containsExactly(true,
				true);
	}

	@Test
	void anArticleWhoseSupersedingArticleIsRemovedIsFoundWhileTheRunEmbeds() throws IOException {
		write("api-limits-2025", "PUBLIC", null, null, "300 requests per minute.\n");
		write("api-limits", "PUBLIC", null, "api-limits-2025", "600 requests per minute.\n");
		knowledgeImport.run();

		Files.delete(folder.resolve("api-limits.md"));
		write("billing", "PUBLIC", null, null, "Plans and invoices.\n");
		var flags = new ArrayList<Boolean>();
		embeddings.beforeEach(() -> flags.add(stored("api-limits-2025").getFirst().superseded()));
		knowledgeImport.run();

		assertThat(flags).as("the flag while billing is embedded").containsExactly(false);
	}

	@Test
	void aNewVisibilityWithANewEmbeddingVersionIsNotFoundUntilItIsEmbeddedAgain() throws IOException {
		write("sla", "PUBLIC", null, null, "Four hours.\n");
		knowledgeImport.run();

		write("sla", "INTERNAL", null, null, "Four hours.\n");
		masker.version("with Polish names");
		embeddings.failing(true);
		knowledgeImport.run();

		assertThat(stored("sla")).isEmpty();
	}

	@Test
	void anArticleNamingAnUnknownOrganizationIsSkipped() throws IOException {
		write("sla-umbrella", "ORGANIZATION", "Umbrella " + UUID.randomUUID(), null, "Two hours.\n");
		write("billing", "PUBLIC", null, null, "Plans and invoices.\n");

		knowledgeImport.run();

		assertThat(stored("sla-umbrella")).isEmpty();
		assertThat(stored("billing")).hasSize(1);
	}

	@Test
	void theEmbeddedTextIsMaskedWhileTheStoredTextIsNot() throws IOException {
		masker.masking("Jan Kowalski");
		write("contacts", "INTERNAL", null, null, "Escalate to Jan Kowalski.\n");
		var ticket = resolvedTicket("Remove Jan Kowalski", "Please remove Jan Kowalski.", "Removed.");

		knowledgeImport.run();

		assertThat(stored("contacts")).singleElement().satisfies(chunk -> {
			assertThat(chunk.text()).isEqualTo("Escalate to Jan Kowalski.");
			assertThat(chunk.embeddedText()).isEqualTo("Title of contacts\n\nEscalate to <PERSON>.");
		});
		assertThat(stored(ticket)).singleElement().satisfies(chunk -> {
			assertThat(chunk.title()).isEqualTo("Remove Jan Kowalski");
			assertThat(chunk.text()).contains("Please remove Jan Kowalski.");
			assertThat(chunk.embeddedText()).doesNotContain("Jan Kowalski").contains("Please remove <PERSON>.");
		});
	}

	@Test
	void aSourceTheModelRefusesIsSkippedWhileTheOthersAreStoredAndTheNextRunTriesItAgain(CapturedOutput output)
			throws IOException {
		write("a-long-article", "PUBLIC", null, null, "A paragraph longer than the model takes.\n");
		write("billing", "PUBLIC", null, null, "Plans and invoices.\n");
		var ticket = resolvedTicket("Charged twice", "Two invoices for March.", "Refunded.");
		embeddings.rejecting("longer than the model takes");

		knowledgeImport.run();

		assertThat(stored("a-long-article")).isEmpty();
		assertThat(stored("billing")).hasSize(1);
		assertThat(stored(ticket)).hasSize(1);
		assertThat(output.getOut()).contains("The knowledge import skipped ARTICLE a-long-article, whose text the "
				+ "embedding model refused, and tries it again on its next run: LiteLLM answered 400 "
				+ "(com.openai.errors.BadRequestException)");

		embeddings.rejecting(null);
		knowledgeImport.run();

		assertThat(stored("a-long-article")).hasSize(1);
	}

	@Test
	void anOutageStopsTheRunAtTheFirstSourceItReachesAndTheNextRunTriesAgain(CapturedOutput output)
			throws IOException {
		write("billing", "PUBLIC", null, null, "Plans and invoices.\n");
		write("notifications", "PUBLIC", null, null, "Email and in-app.\n");
		embeddings.failing(true);
		var attempts = new AtomicInteger();
		var countingMasker = new PersonalDataMasker() {

			@Override
			public String mask(String text) {
				attempts.incrementAndGet();
				return text;
			}

			@Override
			public String version() {
				return masker.version();
			}

		};
		new KnowledgeImport(new ArticleFiles("file:" + folder + "/*.md"), organizations, tickets, chunks,
				new MaskedEmbedding(countingMasker, embeddings, MODEL), clock).run();

		assertThat(attempts).hasValue(1);
		assertThat(stored("billing")).isEmpty();
		assertThat(stored("notifications")).isEmpty();
		assertThat(output.getOut()).contains("The knowledge import stopped at ARTICLE billing and tries again on its "
				+ "next run: LiteLLM answered 500 (com.openai.errors.InternalServerException)");

		embeddings.failing(false);
		knowledgeImport.run();

		assertThat(stored("billing")).hasSize(1);
		assertThat(stored("notifications")).hasSize(1);
	}

	private void write(String id, String visibility, @Nullable String organization, @Nullable String supersedes,
			String body) throws IOException {
		Files.writeString(folder.resolve(id + ".md"), """
				---
				id: %s
				title: Title of %s
				collection: FAQ
				visibility: %s
				%s%supdated: 2026-10-01
				---
				%s""".formatted(id, id, visibility, organization == null ? "" : "organization: " + organization + "\n",
				supersedes == null ? "" : "supersedes: " + supersedes + "\n", body));
	}

	/// A resolved ticket of [#organizationId], by a customer of its own; returns its reference number.
	private String resolvedTicket(String title, String description, String resolution) {
		var authorId = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO app_user (id, email, display_name, password_hash, roles, organization_id, language,
				                      created_at, updated_at)
				VALUES (:id, :email, 'Customer', '{noop}x', ARRAY['USER']::text[], :organizationId, 'en', now(), now())
				""")
				.param("id", authorId)
				.param("email", authorId + "@knowledge.test")
				.param("organizationId", organizationId)
				.update();
		var number = jdbc.sql("""
				INSERT INTO ticket (id, title, description, organization_id, author_id, status, resolution, created_at,
				                    updated_at)
				VALUES (:id, :title, :description, :organizationId, :authorId, 'RESOLVED', :resolution, now(), now())
				RETURNING number
				""")
				.param("id", UUID.randomUUID())
				.param("title", title)
				.param("description", description)
				.param("organizationId", organizationId)
				.param("authorId", authorId)
				.param("resolution", resolution)
				.query(Long.class)
				.single();
		return "RET-" + number;
	}

	private List<StoredChunk> stored(String sourceId) {
		return jdbc.sql("""
				SELECT source_kind, ordinal, visibility, organization_id, superseded, title, headings, collection,
				       updated_on, text, resolution, embedded_text, embedding_model
				FROM knowledge_chunk
				WHERE source_id = :sourceId
				ORDER BY ordinal
				""")
				.param("sourceId", sourceId)
				.query((rs, rowNum) -> new StoredChunk(rs.getString("source_kind"), rs.getInt("ordinal"),
						rs.getString("visibility"), rs.getObject("organization_id", UUID.class),
						rs.getBoolean("superseded"), rs.getString("title"),
						List.of((String[]) rs.getArray("headings").getArray()),
						rs.getString("collection"), rs.getObject("updated_on", LocalDate.class), rs.getString("text"),
						rs.getString("resolution"), rs.getString("embedded_text"), rs.getString("embedding_model")))
				.list();
	}

	private record StoredChunk(String sourceKind, int ordinal, String visibility, @Nullable UUID organizationId,
			boolean superseded, String title, List<String> headings, @Nullable String collection,
			LocalDate updatedOn, String text, @Nullable String resolution, String embeddedText, String embeddingModel) {
	}

}
