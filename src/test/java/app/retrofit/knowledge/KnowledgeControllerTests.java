package app.retrofit.knowledge;

import static app.retrofit.knowledge.StubEmbeddingModel.vector;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;

import app.retrofit.RandomPortContext;
import app.retrofit.TestOrganizations;
import app.retrofit.TestUsers;
import app.retrofit.auth.Role;
import app.retrofit.knowledge.KnowledgeChunks.EmbeddedSection;
import app.retrofit.knowledge.KnowledgeChunks.SourceKey;
import app.retrofit.knowledge.KnowledgeConfiguration.KnowledgeProperties;
import app.retrofit.personaldata.StubPersonalDataMasker;

/// `GET /api/knowledge/search` and `GET /api/knowledge/articles/{id}`: the audience comes from the signed-in caller,
/// and an article the caller may not read is the same 404 as one that does not exist. The chunks are stored for real,
/// under the configured embedding model, and removed after each test; the regular tests' stub model and masker stand in
/// for LiteLLM and Presidio ([KnowledgeTestConfiguration]).
class KnowledgeControllerTests extends RandomPortContext {

	private static final String PROBLEMS = "https://retrofit.app/problems/";

	private static final String QUERY = "How do I change the plan?";

	private static final ParameterizedTypeReference<Map<String, Object>> JSON_OBJECT = new ParameterizedTypeReference<>() {
	};

	private static final ParameterizedTypeReference<List<Map<String, Object>>> JSON_ARRAY = new ParameterizedTypeReference<>() {
	};

	@Autowired
	PasswordEncoder passwordEncoder;

	@Autowired
	KnowledgeChunks chunks;

	@Autowired
	KnowledgeProperties properties;

	@Autowired
	StubEmbeddingModel embeddings;

	@Autowired
	StubPersonalDataMasker masker;

	final List<SourceKey> stored = new ArrayList<>();

	final String suffix = "-" + UUID.randomUUID();

	TestUsers users;

	TestOrganizations organizations;

	UUID ownOrganization;

	UUID otherOrganization;

	@BeforeEach
	void setUp() {
		users = new TestUsers(jdbc, passwordEncoder);
		organizations = new TestOrganizations(jdbc);
		ownOrganization = organizations.createOrganization("Own-", 240);
		otherOrganization = organizations.createOrganization("Other-", 240);
		embeddings.answering(QUERY, vector(1, 0));
	}

	@AfterEach
	void removeTheChunks() {
		chunks.delete(stored);
		embeddings.clear();
		masker.reset();
	}

	@Test
	void aCustomerFindsThePublicChunksAndTheirOrganizationsWithoutAScore() {
		store("other-sla", new Visibility.Organization(otherOrganization), vector(1, 0.01f));
		store("escalation-rules", new Visibility.Internal(), vector(1, 0.02f));
		store("own-sla", new Visibility.Organization(ownOrganization), vector(1, 0.1f));
		store("billing", new Visibility.Public(), vector(1, 0.2f));

		var response = search(customerIn(ownOrganization), QUERY);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(response.getBody()).extracting(result -> result.get("sourceId"))
				.containsExactly("own-sla" + suffix, "billing" + suffix);
		assertThat(response.getBody().getFirst()).isEqualTo(nullableMap(
				"chunkId", new SourceKey(SourceKind.ARTICLE, "own-sla" + suffix).chunkId(0).toString(),
				"kind", "ARTICLE",
				"sourceId", "own-sla" + suffix,
				"title", "Title of own-sla",
				"headings", List.of("Changing the plan"),
				"collection", "FAQ",
				"updatedOn", "2026-10-01",
				"visibility", "ORGANIZATION",
				"organizationId", ownOrganization.toString(),
				"text", "Text of own-sla.",
				"resolution", null,
				"match", "CLOSE"));
	}

	@Test
	void supportStaffFindEveryVisibility() {
		store("other-sla", new Visibility.Organization(otherOrganization), vector(1, 0.01f));
		store("escalation-rules", new Visibility.Internal(), vector(1, 0.02f));

		var response = search(supportStaff(), QUERY);

		assertThat(response.getBody()).extracting(result -> result.get("sourceId"))
				.containsExactly("other-sla" + suffix, "escalation-rules" + suffix);
		assertThat(response.getBody().get(1)).containsEntry("visibility", "INTERNAL").containsEntry("organizationId",
				null);
	}

	@Test
	void aBlankOrOverlongQueryIsRefused() {
		var session = supportStaff();

		var blank = searchForProblem(session, " ");
		var overlong = searchForProblem(session, "a".repeat(1001));

		assertThat(blank.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(blank.getBody()).containsEntry("type", PROBLEMS + "validation");
		assertThat(blank.getBody().get("errors").toString()).contains("field.required");
		assertThat(overlong.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(overlong.getBody().get("errors").toString()).contains("field.too-long");
	}

	@Test
	void withoutPresidioTheSearchIsUnavailable() {
		masker.failing(true);

		var response = searchForProblem(supportStaff(), QUERY);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
		assertThat(response.getBody()).containsEntry("type", PROBLEMS + "knowledge/unavailable");
		assertThat(embeddings.embedded()).isEmpty();
	}

	@Test
	void anAnonymousSearchIsUnauthenticated() {
		var response = http().get().uri("/api/knowledge/search?query={query}", QUERY).retrieve()
				.toEntity(JSON_OBJECT);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void anArticleIsReadWithItsSectionsInOrder() {
		var id = storeArticle("billing", new Visibility.Public(), List.of(new Source.Section(List.of(), "Plans."),
				new Source.Section(List.of("Invoices"), "PDF invoices."),
				new Source.Section(List.of("Invoices", "VAT"), "With VAT.")));

		var response = article(customerIn(ownOrganization), id);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		var sections = new ArrayList<Map<String, Object>>();
		sections.add(Map.of("headings", List.of(), "text", "Plans."));
		sections.add(Map.of("headings", List.of("Invoices"), "text", "PDF invoices."));
		sections.add(Map.of("headings", List.of("Invoices", "VAT"), "text", "With VAT."));
		assertThat(response.getBody()).isEqualTo(nullableMap("id", id, "title", "Title of billing",
				"collection", "FAQ", "updatedOn", "2026-10-01", "visibility", "PUBLIC", "organizationId", null,
				"sections", sections));
	}

	@Test
	void anotherOrganizationsArticleIsNotFoundForACustomer() {
		var id = storeArticle("other-sla", new Visibility.Organization(otherOrganization), List.of(section()));
		var session = customerIn(ownOrganization);

		var foreign = article(session, id);
		var unknown = article(session, "no-such-article" + suffix);

		assertThat(foreign.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(foreign.getBody()).containsEntry("type", PROBLEMS + "knowledge/article-not-found");
		assertThat(foreign.getBody()).isEqualTo(unknown.getBody());
	}

	@Test
	void anInternalArticleIsNotFoundForACustomerAndReadBySupportStaff() {
		var id = storeArticle("escalation-rules", new Visibility.Internal(), List.of(section()));

		var customer = article(customerIn(ownOrganization), id);
		var support = article(supportStaff(), id);

		assertThat(customer.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(customer.getBody()).containsEntry("type", PROBLEMS + "knowledge/article-not-found");
		assertThat(support.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(support.getBody()).containsEntry("visibility", "INTERNAL");
	}

	@Test
	void aCustomerReadsTheirOrganizationsArticle() {
		var id = storeArticle("own-sla", new Visibility.Organization(ownOrganization), List.of(section()));

		var response = article(customerIn(ownOrganization), id);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(response.getBody()).containsEntry("visibility", "ORGANIZATION")
				.containsEntry("organizationId", ownOrganization.toString());
	}

	/// An article of one section, nearer to the query the more it is placed by `embedding`.
	private void store(String name, Visibility visibility, float[] embedding) {
		var id = name + suffix;
		var section = section();
		var source = new Source(SourceKind.ARTICLE, id, visibility, "Title of " + name, "FAQ",
				LocalDate.of(2026, 10, 1), List.of(new Source.Section(section.headings(), "Text of " + name + ".")));
		chunks.replace(source, "hash", false,
				List.of(new EmbeddedSection(source.sections().getFirst(), "Embedded.", embedding)),
				properties.embeddingModel(), Instant.now());
		stored.add(new SourceKey(SourceKind.ARTICLE, id));
	}

	/// Returns the stored article's id.
	private String storeArticle(String name, Visibility visibility, List<Source.Section> sections) {
		var id = name + suffix;
		var source = new Source(SourceKind.ARTICLE, id, visibility, "Title of " + name, "FAQ",
				LocalDate.of(2026, 10, 1), sections);
		chunks.replace(source, "hash", false, sections.stream()
				.map(section -> new EmbeddedSection(section, "Embedded.", vector(1)))
				.toList(), properties.embeddingModel(), Instant.now());
		stored.add(new SourceKey(SourceKind.ARTICLE, id));
		return id;
	}

	private static Source.Section section() {
		return new Source.Section(List.of("Changing the plan"), "Owners change the plan.");
	}

	private String customerIn(UUID organizationId) {
		var customer = users.create(Role.USER);
		organizations.moveCustomer(customer.id(), organizationId);
		return login(customer.email(), customer.password());
	}

	private String supportStaff() {
		var support = users.create(Role.SUPPORT);
		return login(support.email(), support.password());
	}

	private ResponseEntity<List<Map<String, Object>>> search(String session, String query) {
		return http().get().uri("/api/knowledge/search?query={query}", query)
				.header(HttpHeaders.COOKIE, "SESSION=" + session)
				.retrieve()
				.toEntity(JSON_ARRAY);
	}

	private ResponseEntity<Map<String, Object>> searchForProblem(String session, String query) {
		return http().get().uri("/api/knowledge/search?query={query}", query)
				.header(HttpHeaders.COOKIE, "SESSION=" + session)
				.retrieve()
				.toEntity(JSON_OBJECT);
	}

	private ResponseEntity<Map<String, Object>> article(String session, String id) {
		return http().get().uri("/api/knowledge/articles/{id}", id)
				.header(HttpHeaders.COOKIE, "SESSION=" + session)
				.retrieve()
				.toEntity(JSON_OBJECT);
	}

	/// A map that may hold `null` values, which `Map.of` refuses; `entries` alternate keys and values.
	private static Map<String, Object> nullableMap(Object... entries) {
		var map = new HashMap<String, Object>();
		for (var index = 0; index < entries.length; index += 2) {
			map.put((String) entries[index], entries[index + 1]);
		}
		return map;
	}

}
