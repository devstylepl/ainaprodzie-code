package app.retrofit.chat;

import java.util.stream.IntStream;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import app.retrofit.knowledge.Audience;
import app.retrofit.knowledge.KnowledgeResult;
import app.retrofit.knowledge.KnowledgeSearch;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;

/// The chat's search of the knowledge base (knowledge ADR 0005), for every role. It searches for the audience of the
/// signed-in user the turn looked up, from the tool context, so the model never chooses whose knowledge it reads
/// (knowledge ADR 0001). The chunks it found go to the user as they are, in a `sources` event, and to the model
/// numbered, for citing. The search is observed, so the trace shows it as a retriever with its chunks and their
/// distances (knowledge ADR 0005).
///
/// The description is a prompt for the model; change it only together with the evaluations.
@Component
class KnowledgeTools {

	static final String SEARCH_KNOWLEDGE = "searchKnowledge";

	static final String NOTHING_FOUND = "Nothing relevant was found in the knowledge base.";

	/// What the model reads for a blank query, which the search would refuse as unavailable: the model searches again
	/// instead of telling the user that the knowledge base is down or covers nothing, as no search ran.
	static final String BLANK_QUERY = "The query was blank. "
			+ "Search again with what the user wants to know, in words.";

	private final KnowledgeSearch search;

	private final ObservationRegistry observations;

	KnowledgeTools(KnowledgeSearch search, ObservationRegistry observations) {
		this.search = search;
		this.observations = observations;
	}

	@Tool(name = SEARCH_KNOWLEDGE, description = """
			Search the knowledge base: the product documentation, the FAQ, the support rules, the SLA terms of the \
			user's organization and the resolutions of resolved tickets. Use it for questions about how the product \
			works, how to do something in it, and the support's rules and terms, not for the state of a ticket. It \
			returns at most five sources, numbered, nearest first, each with the day it was last updated, or a \
			sentence saying that nothing relevant was found.""")
	KnowledgeSearchResult searchKnowledge(@ToolParam(description = "What the user wants to know, as a short phrase "
			+ "in English whatever the language of the conversation, e.g. change the billing plan to yearly")
			String query, ToolContext toolContext) {
		if (query.isBlank()) {
			return new KnowledgeSearchResult.BlankQuery(BLANK_QUERY);
		}
		var turn = ChatTurn.of(toolContext);
		var audience = Audience.of(turn.caller());
		var context = new KnowledgeSearchObservationContext(query);
		var found = Observation.createNotStarted(KnowledgeSearchObservationContext.NAME, () -> context, observations)
				.contextualName("knowledge search")
				.observe(() -> {
					var chunks = search.search(query, audience);
					context.found(chunks);
					return chunks;
				});
		if (found.isEmpty()) {
			return new KnowledgeSearchResult.NothingFound(NOTHING_FOUND);
		}
		var first = turn.sources(found.stream().map(KnowledgeResult::of).toList());
		return new KnowledgeSearchResult.Sources(IntStream.range(0, found.size())
				.mapToObj(index -> KnowledgeSearchResult.Source.of(first + index, found.get(index)))
				.toList());
	}

}
