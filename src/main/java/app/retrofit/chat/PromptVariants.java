package app.retrofit.chat;

import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import app.retrofit.organization.Caller;
import tools.jackson.databind.json.JsonMapper;

/// The three prompt variants and which one a question gets: a customer's and support staff's, each with the read
/// tools, the search of the knowledge base (knowledge ADR 0005) and the write tools of that role (chat ADR 0011), and
/// one for both roles with the read tools and the search alone while support staff have stopped the chat's actions
/// (chat ADR 0022). A tool the model is not given is one no prompt injection can make it call, and a variant's prompt
/// names no write tool the variant lacks (chat ADR 0024). Each variant's tools go in a fixed order, sorted by name, so
/// every request of the variant has the same prefix (chat ADR 0008), and the model reads their results pseudonymized
/// (chat ADR 0009). Each tool counts its call, so the tickets and the sources it returns reach the user under that
/// call (chat ADR 0010).
@Component
class PromptVariants {

	private static final Set<String> CUSTOMER_WRITES = Set.of(TicketWriteTools.RAISE_TICKET,
			TicketWriteTools.CLOSE_TICKET);

	private static final Set<String> SUPPORT_WRITES = Set.of(TicketWriteTools.CLOSE_TICKET,
			TicketWriteTools.ADD_COMMENT, TicketWriteTools.ASSIGN_TICKET);

	private final PromptVariant customer;

	private final PromptVariant support;

	private final PromptVariant stopped;

	PromptVariants(TicketReadTools readTools, KnowledgeTools knowledgeTools, TicketWriteTools writeTools,
			JsonMapper json,
			@Value("classpath:prompts/chat-system.st") Resource common,
			@Value("classpath:prompts/chat-system-customer.st") Resource customerPart,
			@Value("classpath:prompts/chat-system-support.st") Resource supportPart,
			@Value("classpath:prompts/chat-system-stopped.st") Resource stoppedPart) {
		var reads = Stream.concat(callbacks(readTools).stream(), callbacks(knowledgeTools).stream()).toList();
		var writes = callbacks(writeTools);
		var customerWrites = Stream.concat(named(writes, CUSTOMER_WRITES),
				callbacks(writeTools.customerComment()).stream());
		customer = new PromptVariant(SystemPrompt.compose("chat-system-customer", common, customerPart),
				pseudonymizing(Stream.concat(reads.stream(), customerWrites).toList(), json));
		support = new PromptVariant(SystemPrompt.compose("chat-system-support", common, supportPart),
				pseudonymizing(Stream.concat(reads.stream(), named(writes, SUPPORT_WRITES)).toList(), json));
		stopped = new PromptVariant(SystemPrompt.composeLast("chat-system-stopped", common, stoppedPart),
				pseudonymizing(reads, json));
	}

	PromptVariant of(Caller caller, boolean actionsStopped) {
		if (actionsStopped) {
			return stopped;
		}
		return switch (caller) {
			case Caller.Customer _ -> customer;
			case Caller.Support _ -> support;
		};
	}

	List<PromptVariant> all() {
		return List.of(customer, support, stopped);
	}

	private static Stream<ToolCallback> named(List<ToolCallback> tools, Set<String> names) {
		return tools.stream().filter(tool -> names.contains(tool.getToolDefinition().name()));
	}

	private static List<ToolCallback> callbacks(Object tools) {
		return List.of(MethodToolCallbackProvider.builder().toolObjects(tools).build().getToolCallbacks());
	}

	private static List<ToolCallback> pseudonymizing(List<ToolCallback> tools, JsonMapper json) {
		return tools.stream()
				.sorted(Comparator.comparing(tool -> tool.getToolDefinition().name()))
				.map(tool -> ChatTurn.tool(tool, json))
				.toList();
	}

}
