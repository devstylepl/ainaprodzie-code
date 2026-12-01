package app.retrofit.chat;

import java.util.List;

import org.springframework.ai.tool.ToolCallback;

/// What the model is given for one question besides the conversation: the system prompt and the tools it names, chosen
/// together so the prompt speaks of no tool the question lacks (chat ADR 0024).
record PromptVariant(SystemPrompt prompt, List<ToolCallback> tools) {
}
