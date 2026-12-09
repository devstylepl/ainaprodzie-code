package app.retrofit.knowledge;

import java.time.Clock;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import app.retrofit.organization.OrganizationAccess;
import app.retrofit.personaldata.PersonalDataMasker;
import app.retrofit.ticket.TicketQueries;

/// The knowledge base's beans and its `retrofit.knowledge` keys.
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(KnowledgeConfiguration.KnowledgeProperties.class)
class KnowledgeConfiguration {

	/// `embeddingModel`: the provider model behind the LiteLLM alias `embedding`, which every chunk names, because
	/// LiteLLM reports only the alias (knowledge ADR 0004). `search`: how many chunks a search returns at most, the
	/// largest cosine distance a returned chunk may have from the query (knowledge ADR 0006), and the largest a close
	/// match may have (knowledge ADR 0011).
	@ConfigurationProperties("retrofit.knowledge")
	record KnowledgeProperties(String embeddingModel, Search search) {

		record Search(double maxDistance, double closeDistance, int limit) {
		}

	}

	/// The one way the search and the import embed a text: masked first, under the configured model (knowledge ADR
	/// 0004).
	@Bean
	MaskedEmbedding maskedEmbedding(PersonalDataMasker masker, EmbeddingModel embeddingModel,
			KnowledgeProperties properties) {
		return new MaskedEmbedding(masker, embeddingModel, properties.embeddingModel());
	}

	@Bean
	KnowledgeSearch knowledgeSearch(KnowledgeChunks chunks, MaskedEmbedding embedding, KnowledgeProperties properties) {
		var search = properties.search();
		return new KnowledgeSearch(chunks, embedding, search.maxDistance(), search.closeDistance(), search.limit());
	}

	/// The import of the app's own articles and the resolved tickets, in the background when the app starts and then
	/// after every `retrofit.knowledge.import.interval` (knowledge ADR 0003). The regular tests switch it off and build
	/// their own import, since they run without a model.
	@Configuration(proxyBeanMethods = false)
	@EnableScheduling
	@ConditionalOnBooleanProperty(name = "retrofit.knowledge.import.enabled", matchIfMissing = true)
	static class ScheduledImport {

		private final KnowledgeImport knowledgeImport;

		ScheduledImport(OrganizationAccess organizations, TicketQueries tickets, KnowledgeChunks chunks,
				MaskedEmbedding embedding, Clock clock) {
			this.knowledgeImport = new KnowledgeImport(new ArticleFiles(ArticleFiles.CORPUS), organizations, tickets,
					chunks, embedding, clock);
		}

		/// Synchronized because the chat's evaluations run it too, between the scheduled runs: two runs at once would
		/// both replace a changed source's chunks.
		@Scheduled(initialDelay = 0, fixedDelayString = "${retrofit.knowledge.import.interval}")
		synchronized void run() {
			knowledgeImport.run();
		}

	}

}
