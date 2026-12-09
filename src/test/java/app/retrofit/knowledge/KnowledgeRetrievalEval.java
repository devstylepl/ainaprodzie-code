package app.retrofit.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import app.retrofit.TestcontainersConfiguration;
import app.retrofit.knowledge.RetrievalScore.Hit;
import app.retrofit.organization.Organization;
import app.retrofit.organization.OrganizationAccess;
import app.retrofit.personaldata.PersonalDataMasker;
import app.retrofit.ticket.TicketQueries;

/// The search against real embeddings, on the demo corpus and the demo tickets (knowledge ADR 0007): each query of the
/// dataset is searched for its audience through the real masker and the `embedding` alias, and the run scores recall
/// at five and the mean reciprocal rank over the whole dataset against a threshold for each. The same run calibrates
/// the distance threshold (knowledge ADR 0008): the questions on the topic the corpus leaves out must find nothing
/// within `retrofit.knowledge.search.max-distance`, and the report says how large the threshold could be.
///
/// Run with `./mvnw test -Peval -Dtest=KnowledgeRetrievalEval` and the key of the embedding alias exported
/// (`GEMINI_API_KEY` for the committed one). The report goes to `target/knowledge-retrieval-eval-report.md`.
///
/// Chunks are named `<article id>#<ordinal>` (`billing-and-plans#3`, ordinal 0 being the introduction) or by a
/// ticket's reference number (`RET-1024`), which the fresh demo seed always assigns the same way.
@Tag("eval")
@SpringBootTest(properties = { "spring.liquibase.contexts=schema,dev",
		// The eval imports the corpus itself and waits for it.
		"retrofit.knowledge.import.enabled=false",
		"management.tracing.export.enabled=false", "management.opentelemetry.tracing.export.otlp.endpoint=unused" })
@Import({ TestcontainersConfiguration.class, KnowledgeEvalConfiguration.class })
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class KnowledgeRetrievalEval {

	/// The scores of the calibrating run on gemini-embedding-2 less about one miss each (knowledge ADR 0008): a chunk
	/// ranked a place lower passes, a second query that loses its chunks fails.
	static final double RECALL_AT_FIVE_THRESHOLD = 0.8;

	static final double MRR_THRESHOLD = 0.75;

	/// How many chunks each search ranks: more than five, so a miss shows how far down its chunk was.
	private static final int RANKED = 20;

	private static final String SUPPORT = "Support";

	private static final String ACME = "Acme Corp";

	private static final String GLOBEX = "Globex";

	private static final String INITECH = "Initech";

	/// One query, the audience it searches for (`Support` or an organization's customers) and the chunks it expects
	/// among the first five; none for a question the knowledge base cannot answer.
	record Case(String query, String audience, Set<String> expected) {

		Case(String query, String audience, String... expected) {
			this(query, audience, Set.of(expected));
		}

	}

	static final List<Case> DATASET = List.of(
			// The superseded article (api-limits-2025) would answer these, with the old limit and without webhooks.
			new Case("How many API requests per minute can we send?", SUPPORT, "api-limits#1"),
			new Case("Is there a webhook when a task changes status?", GLOBEX, "api-limits#3"),
			// Exact terms: a header, an error message, a setting's name.
			new Case("What does the X-RateLimit-Remaining header mean?", INITECH, "api-limits#1"),
			new Case("How do I verify the X-Taskline-Signature header?", SUPPORT, "api-limits#3"),
			new Case("Okta sign-in fails with Invalid SAML response: signature validation failed", ACME,
					"sso-and-sign-in#2", "RET-1010"),
			new Case("Assertion not yet valid when signing in through ADFS", GLOBEX, "sso-and-sign-in#2", "RET-1015"),
			new Case("Where is the Week starts on setting?", INITECH, "faq#4"),
			// Answered only by a ticket's resolution.
			new Case("We were charged twice for one month. Will we get a refund?", ACME, "RET-1014"),
			new Case("Can a recurring task repeat every second Tuesday?", ACME, "RET-1006"),
			new Case("Can one task block another, like dependencies in MS Project?", INITECH, "RET-1001"),
			new Case("Every attachment link returns 404 Not found", INITECH, "RET-1009"),
			// An article and a newer ticket's resolution disagree: both are expected.
			new Case("How do I open a CSV export in Excel without garbled Polish letters?", ACME,
					"import-and-export#4", "RET-1024"),
			// Internal articles for support staff, an organization's addendum for its customers.
			new Case("When must a bug be escalated to engineering?", SUPPORT, "escalation-rules#1"),
			new Case("Does URGENT in a ticket's title raise its priority?", SUPPORT, "prioritization-rules#5"),
			new Case("How quickly must support give the first response to our tickets?", ACME, "sla-acme-corp#1"),
			new Case("What service credit do we get when the response deadline is breached?", GLOBEX,
					"sla-globex#3"),
			new Case("How do I import my projects from Jira Cloud?", INITECH, "import-and-export#1"),
			new Case("Do guests count as paid seats?", GLOBEX, "faq#2", "billing-and-plans#1"),
			// The topic the corpus leaves out.
			new Case("Can I use the mobile app offline?", SUPPORT),
			// Polish, through the same English masker.
			new Case("Jak zmienić plan na roczny?", INITECH, "billing-and-plans#3"),
			new Case("Jak przenieść zadanie do innego projektu?", ACME, "projects-and-permissions#3", "RET-1011"),
			new Case("Gdzie pobiorę faktury PDF?", GLOBEX, "billing-and-plans#4"),
			new Case("Jak wymusić uwierzytelnianie dwuskładnikowe dla wszystkich członków?", ACME,
					"sso-and-sign-in#4"),
			new Case("Dlaczego przypomnienia o terminie przychodzą wieczorem dzień wcześniej?", INITECH,
					"notifications#3", "RET-1013"),
			new Case("Czy dostaniemy zwrot za podwójne obciążenie karty?", ACME, "RET-1014"),
			new Case("Jak skonfigurować SCIM z Azure AD?", GLOBEX, "sso-and-sign-in#5"),
			new Case("Kiedy eskalować błąd do zespołu inżynierów?", SUPPORT, "escalation-rules#1"),
			new Case("Ile wynosi rekompensata za przekroczenie czasu pierwszej odpowiedzi?", GLOBEX, "sla-globex#3"),
			new Case("Czy można przywrócić usunięte zadanie?", ACME, "faq#3"),
			new Case("Czy aplikacja mobilna działa offline?", SUPPORT));

	@Autowired
	OrganizationAccess organizations;

	@Autowired
	TicketQueries tickets;

	@Autowired
	KnowledgeChunks chunks;

	@Autowired
	PersonalDataMasker masker;

	@Autowired
	MaskedEmbedding embedding;

	@Autowired
	Clock clock;

	@Autowired
	JdbcClient jdbc;

	@Value("${retrofit.knowledge.search.max-distance}")
	double maxDistance;

	private RetrievalScore score;

	@BeforeAll
	void importTheCorpusAndSearchTheDataset() {
		new KnowledgeImport(new ArticleFiles(ArticleFiles.CORPUS), organizations, tickets, chunks, embedding, clock)
				.run();
		var labels = chunkLabels();
		assertThat(labels.values()).as("the imported chunks; an import that stopped early logged why")
				.containsAll(DATASET.stream().flatMap(entry -> entry.expected().stream()).toList());

		// No threshold and more than five, so the report shows every distance; the score applies both.
		var search = new KnowledgeSearch(chunks, embedding, 2, 2, RANKED);
		var organizationIds = organizations.all().stream()
				.collect(Collectors.toMap(Organization::name, Organization::id));
		score = new RetrievalScore(DATASET.stream().map(entry -> {
			var audience = SUPPORT.equals(entry.audience()) ? new Audience.Support()
					: new Audience.Customer(organizationIds.get(entry.audience()));
			var ranked = search.search(entry.query(), audience).stream()
					.map(chunk -> new Hit(labels.get(chunk.id()), chunk.distance()))
					.toList();
			return new RetrievalScore.Query(entry.query(), entry.audience(), masker.mask(entry.query()),
					entry.expected(), ranked);
		}).toList(), maxDistance);
	}

	@AfterAll
	void writeTheReport() throws IOException {
		if (score == null) {
			return;
		}
		var text = "Embedding model " + embedding.model() + "\n\n" + score.render();
		System.out.println(text);
		var file = Path.of("target", "knowledge-retrieval-eval-report.md");
		Files.createDirectories(file.getParent());
		Files.writeString(file, text);
	}

	@Test
	void theSearchRanksTheExpectedChunksAmongTheFirstFive() {
		assertThat(score.recallAtFive()).as("recall@5, misses in the report").isGreaterThanOrEqualTo(
				RECALL_AT_FIVE_THRESHOLD);
		assertThat(score.meanReciprocalRank()).as("MRR, misses in the report").isGreaterThanOrEqualTo(MRR_THRESHOLD);
	}

	@Test
	void theDistanceThresholdFindsNothingForTheTopicTheCorpusLeavesOut() {
		assertThat(score.misses()).as("questions the knowledge base cannot answer that found a chunk")
				.noneMatch(query -> query.expected().isEmpty());
	}

	/// Every chunk's label by its id.
	private Map<UUID, String> chunkLabels() {
		return jdbc.sql("SELECT id, source_kind, source_id, ordinal FROM knowledge_chunk WHERE embedding_model = :model")
				.param("model", embedding.model())
				.query((rs, rowNum) -> Map.entry(rs.getObject("id", UUID.class),
						"ARTICLE".equals(rs.getString("source_kind"))
								? rs.getString("source_id") + "#" + rs.getInt("ordinal")
								: rs.getString("source_id")))
				.list()
				.stream()
				.collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
	}

}
