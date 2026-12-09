package app.retrofit.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Types;
import java.util.Arrays;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import app.retrofit.RandomPortContext;
import app.retrofit.TestOrganizations;

/// The knowledge base's chunk table (knowledge ADR 0002), exercised with real inserts and pgvector's cosine distance.
@Transactional
class KnowledgeChunkSchemaTests extends RandomPortContext {

	private static final int DIMENSIONS = 768;

	@Test
	void chunksRankByCosineDistanceToTheQuery() {
		var sourceId = newSourceId();
		insert(article(sourceId, 0).title("Far").embedding(vector(0, 1)));
		insert(article(sourceId, 1).title("Nearest").embedding(vector(1, 0.1)));
		insert(article(sourceId, 2).title("Near").embedding(vector(1, 0.5)));

		var titles = jdbc.sql("""
				SELECT title FROM knowledge_chunk
				WHERE source_id = :sourceId
				ORDER BY embedding <=> CAST(:query AS vector)
				""")
				.param("sourceId", sourceId)
				.param("query", vector(1, 0.1))
				.query(String.class)
				.list();

		assertThat(titles).containsExactly("Nearest", "Near", "Far");
	}

	@Test
	void embeddingOfAnotherDimensionIsRejected() {
		assertThatThrownBy(() -> insert(article(newSourceId(), 0).embedding("[1,0,0]")))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("expected 768 dimensions");
	}

	@Test
	void anOrganizationChunkNamesItsOrganization() {
		var organizationId = new TestOrganizations(jdbc).createOrganization("Acme-", 60);
		insert(article(newSourceId(), 0).visibility("ORGANIZATION").organization(organizationId));

		assertThatThrownBy(() -> insert(article(newSourceId(), 0).visibility("ORGANIZATION")))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("knowledge_chunk_organization_check");
	}

	@Test
	void onlyAnOrganizationChunkNamesAnOrganization() {
		var organizationId = new TestOrganizations(jdbc).createOrganization("Acme-", 60);

		assertThatThrownBy(() -> insert(article(newSourceId(), 0).visibility("PUBLIC").organization(organizationId)))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("knowledge_chunk_organization_check");
	}

	@Test
	void anOrganizationsChunksGoWithIt() {
		var organizationId = new TestOrganizations(jdbc).createOrganization("Acme-", 60);
		var sourceId = newSourceId();
		insert(article(sourceId, 0).visibility("ORGANIZATION").organization(organizationId));

		jdbc.sql("DELETE FROM organization WHERE id = :id").param("id", organizationId).update();

		assertThat(jdbc.sql("SELECT count(*) FROM knowledge_chunk WHERE source_id = :sourceId")
				.param("sourceId", sourceId)
				.query(Long.class)
				.single()).isZero();
	}

	@Test
	void anArticleChunkHasACollectionAndATicketChunkMayNot() {
		insert(ticket(newSourceId()).collection(null));

		assertThatThrownBy(() -> insert(article(newSourceId(), 0).collection(null)))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("knowledge_chunk_article_collection_check");
	}

	@Test
	void aTicketChunkHasAResolution() {
		var sourceId = newSourceId();
		insert(ticket(sourceId));

		assertThatThrownBy(() -> setResolution(sourceId, null))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("knowledge_chunk_ticket_resolution_check");
	}

	@Test
	void anArticleChunkHasNoResolution() {
		var sourceId = newSourceId();
		insert(article(sourceId, 0));

		assertThatThrownBy(() -> setResolution(sourceId, "Resolution."))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("knowledge_chunk_ticket_resolution_check");
	}

	@Test
	void aSourceHasOneChunkPerOrdinal() {
		var sourceId = newSourceId();
		insert(article(sourceId, 0));

		assertThatThrownBy(() -> insert(article(sourceId, 0)))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("knowledge_chunk_source_ordinal_ux");
	}

	@Test
	void embeddingsHaveAnHnswIndexOnCosineDistance() {
		var definition = jdbc.sql("SELECT indexdef FROM pg_indexes WHERE indexname = 'knowledge_chunk_embedding_ix'")
				.query(String.class)
				.single();

		assertThat(definition).contains("USING hnsw (embedding vector_cosine_ops)");
	}

	private static Chunk article(String sourceId, int ordinal) {
		return new Chunk("ARTICLE", sourceId, ordinal, "PUBLIC", null, "FAQ", "Title", vector(1));
	}

	private static Chunk ticket(String sourceId) {
		return new Chunk("TICKET", sourceId, 0, "PUBLIC", null, null, "Title", vector(1));
	}

	private void insert(Chunk chunk) {
		jdbc.sql("""
				INSERT INTO knowledge_chunk (id, source_kind, source_id, ordinal, content_hash, visibility,
				                             organization_id, superseded, title, headings, collection, updated_on,
				                             text, resolution, embedded_text, embedding_model, embedding, created_at,
				                             updated_at)
				VALUES (:id, :sourceKind, :sourceId, :ordinal, 'hash', :visibility, :organizationId, false, :title,
				        '{Section}', :collection, DATE '2026-10-01', 'Text.',
				        CASE WHEN :sourceKind = 'TICKET' THEN 'Resolution.' END, 'Embedded text.', 'test-model',
				        CAST(:embedding AS vector), now(), now())
				""")
				.param("id", UUID.randomUUID())
				.param("sourceKind", chunk.sourceKind())
				.param("sourceId", chunk.sourceId())
				.param("ordinal", chunk.ordinal())
				.param("visibility", chunk.visibility())
				.param("organizationId", chunk.organizationId(), Types.OTHER)
				.param("collection", chunk.collection(), Types.VARCHAR)
				.param("title", chunk.title())
				.param("embedding", chunk.embedding())
				.update();
	}

	private void setResolution(String sourceId, @Nullable String resolution) {
		jdbc.sql("UPDATE knowledge_chunk SET resolution = :resolution WHERE source_id = :sourceId")
				.param("resolution", resolution, Types.VARCHAR)
				.param("sourceId", sourceId)
				.update();
	}

	private static String newSourceId() {
		return "schema-test-" + UUID.randomUUID();
	}

	/// A vector of [#DIMENSIONS] with the given leading components and zeros after them, in pgvector's text form.
	private static String vector(double... leading) {
		var components = new double[DIMENSIONS];
		System.arraycopy(leading, 0, components, 0, leading.length);
		return Arrays.toString(components).replace(" ", "");
	}

	private record Chunk(String sourceKind, String sourceId, int ordinal, String visibility,
			@Nullable UUID organizationId, @Nullable String collection, String title, String embedding) {

		Chunk visibility(String visibility) {
			return new Chunk(sourceKind, sourceId, ordinal, visibility, organizationId, collection, title, embedding);
		}

		Chunk organization(UUID organizationId) {
			return new Chunk(sourceKind, sourceId, ordinal, visibility, organizationId, collection, title, embedding);
		}

		Chunk collection(@Nullable String collection) {
			return new Chunk(sourceKind, sourceId, ordinal, visibility, organizationId, collection, title, embedding);
		}

		Chunk title(String title) {
			return new Chunk(sourceKind, sourceId, ordinal, visibility, organizationId, collection, title, embedding);
		}

		Chunk embedding(String embedding) {
			return new Chunk(sourceKind, sourceId, ordinal, visibility, organizationId, collection, title, embedding);
		}

	}

}
