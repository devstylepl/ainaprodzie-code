package app.retrofit.knowledge;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import app.retrofit.knowledge.KnowledgeConfiguration.KnowledgeProperties;

/// Gives every regular test context the [StubEmbeddingModel] in place of the real model, which the `test` profile
/// switches off (`spring.ai.model.embedding: none`), so the app's [KnowledgeSearch] runs without it. Presidio's stub,
/// the [app.retrofit.personaldata.StubPersonalDataMasker], comes from the `personaldata` package's test configuration.
///
/// A plain `@Configuration` found by component scanning, like the chat's `ScriptedChatModelConfiguration`, so the
/// knowledge base's test folder goes away together with it (knowledge ADR 0001). The evaluations run without the
/// `test` profile and get the real model and Presidio.
@Configuration(proxyBeanMethods = false)
@Profile("test")
class KnowledgeTestConfiguration {

	@Bean
	StubEmbeddingModel stubEmbeddingModel() {
		return new StubEmbeddingModel();
	}

	@Bean
	TestKnowledge testKnowledge(KnowledgeChunks chunks, StubEmbeddingModel embeddings, KnowledgeProperties properties) {
		return new TestKnowledge(chunks, embeddings, properties.embeddingModel());
	}

}
