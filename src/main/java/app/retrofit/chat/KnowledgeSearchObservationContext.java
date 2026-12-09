package app.retrofit.chat;

import java.util.List;

import app.retrofit.knowledge.KnowledgeChunk;
import io.micrometer.observation.Observation;

/// One search of the knowledge base by [KnowledgeTools]: the query and, once it answered, the chunks it found with
/// their distances. [ChatTraceContentFilter] puts them on the span as OpenInference's RETRIEVER (knowledge ADR 0005).
final class KnowledgeSearchObservationContext extends Observation.Context {

	/// The observation's name, and so the span's.
	static final String NAME = "retrofit.knowledge.search";

	private final String query;

	private volatile List<KnowledgeChunk> found = List.of();

	KnowledgeSearchObservationContext(String query) {
		this.query = query;
	}

	String query() {
		return query;
	}

	List<KnowledgeChunk> found() {
		return found;
	}

	void found(List<KnowledgeChunk> found) {
		this.found = List.copyOf(found);
	}

}
