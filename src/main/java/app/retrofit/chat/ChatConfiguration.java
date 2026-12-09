package app.retrofit.chat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.InMemoryChatMemoryRepository;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.tool.execution.ToolExecutionExceptionProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import tools.jackson.databind.json.JsonMapper;

/// The chat's one `ChatClient`, built from the builder Spring AI configures for the model in `application.yml`, with
/// the tool call events and the turn budget; its memory; and what the model reads when a tool fails. The system
/// prompt and the tools are a question's prompt variant, so each question brings its own, see [PromptVariants].
///
/// The tool-call limit is `spring.ai.tools.limits` in `application.yml`, which Spring AI applies to the
/// `ToolCallingManager` it builds.
///
/// Scheduling is enabled here, by the feature that needs it: [ChatService] forgets idle conversations on a schedule
/// (chat ADR 0005).
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class ChatConfiguration {

	private static final Logger log = LoggerFactory.getLogger(ChatConfiguration.class);

	/// What the model reads instead of a tool's result when the tool fails: neutral, so the model says it could not
	/// read the tickets rather than guessing at a cause.
	static final String TOOL_FAILURE = "Could not read the tickets right now.";

	/// What the model reads instead when `searchKnowledge` fails, such as when the embedding model cannot be reached
	/// (knowledge ADR 0004). It says what to tell the user (knowledge ADR 0006): left to the system prompt's rule for
	/// a search that found nothing, a model answers "I do not know", as if the knowledge base had been searched.
	static final String KNOWLEDGE_FAILURE = "Could not search the knowledge base right now. Tell the user so: do "
			+ "not answer from what you know yourself, and do not say that the knowledge base has no answer.";

	/// The messages a conversation remembers, its latest ten questions and answers (chat ADR 0005).
	static final int MEMORY_WINDOW = 20;

	@Bean
	ChatClient chatClient(ChatClient.Builder builder, JsonMapper json) {
		return builder.defaultAdvisors(new ToolCallEventsAdvisor(json), new TurnBudgetAdvisor()).build();
	}

	@Bean
	ChatMemory chatMemory() {
		return MessageWindowChatMemory.builder()
				.chatMemoryRepository(new InMemoryChatMemoryRepository())
				.maxMessages(MEMORY_WINDOW)
				.build();
	}

	/// A tool's exception never reaches the model or the user: it is logged with the tool's name and its cause as a
	/// [RedactedFailure], never with the tool's arguments or result, and the model reads [#TOOL_FAILURE], or
	/// [#KNOWLEDGE_FAILURE] for the search of the knowledge base.
	@Bean
	ToolExecutionExceptionProcessor toolExecutionExceptionProcessor() {
		return exception -> {
			var tool = exception.getToolDefinition().name();
			log.warn("Tool {} failed", tool, RedactedFailure.of(exception.getCause()));
			return tool.equals(KnowledgeTools.SEARCH_KNOWLEDGE) ? KNOWLEDGE_FAILURE : TOOL_FAILURE;
		};
	}

}
