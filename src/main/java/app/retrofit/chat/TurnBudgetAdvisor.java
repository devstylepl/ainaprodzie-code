package app.retrofit.chat;

import java.math.BigDecimal;
import java.math.RoundingMode;

import org.jspecify.annotations.Nullable;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.model.ChatResponse;

import com.openai.core.JsonValue;
import com.openai.models.completions.CompletionUsage;

import reactor.core.publisher.Flux;

/// Ends a turn that has spent its turn budget instead of running the tools its model asks for next (chat ADR 0023).
/// It sits inside [ToolCallingAdvisor]'s loop, where it sees every model call of the turn, and adds each call's cost
/// to the request's [ChatTurn].
///
/// The cost is LiteLLM's: `cost`, in US dollars, in the usage of a streamed call. That usage rides on a chunk of its
/// own after the chunk that completes the call's tool calls, so the check waits for the end of the call's stream.
/// Spring AI runs a model call's tools only once that stream has completed, and this advisor ends it with
/// [ChatErrors.TurnBudgetExceeded] instead, so no tool of a stopped call runs. A call that asks for no tool is the
/// answer, which has reached the user by then and is never stopped. A call whose usage has no cost counts as free.
final class TurnBudgetAdvisor implements StreamAdvisor {

	private static final String COST = "cost";

	/// A hundredth of what the cheapest token costs, a cached one at a cent for a million.
	private static final int COST_SCALE = 10;

	@Override
	public String getName() {
		return "Turn budget";
	}

	/// Inside the tool loop and inside [ToolCallEventsAdvisor], next to the model: an error raised here reaches that
	/// advisor in place of the completion it sends a model call's `tool` events on.
	@Override
	public int getOrder() {
		return ToolCallingAdvisor.DEFAULT_ORDER + 200;
	}

	@Override
	public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
		var turn = ChatTurn.of(request);
		return Flux.defer(() -> {
			var call = new ModelCall();
			return chain.nextStream(request)
					.doOnNext(response -> call.read(response.chatResponse()))
					.doOnComplete(() -> {
						turn.spent(call.cost);
						if (call.asksForTools && turn.budgetSpent()) {
							throw new ChatErrors.TurnBudgetExceeded(turn.cost(), turn.budget());
						}
					});
		});
	}

	/// What one model call's chunks said so far.
	private static final class ModelCall {

		private BigDecimal cost = BigDecimal.ZERO;

		private boolean asksForTools;

		void read(@Nullable ChatResponse chunk) {
			if (chunk == null) {
				return;
			}
			asksForTools |= chunk.hasToolCalls();
			var dollars = cost(chunk);
			if (dollars != null) {
				cost = dollars;
			}
		}

		/// Every chunk has a native usage, so a call without a cost is told by the missing property, not by the tokens.
		/// LiteLLM computes the cost in binary floating point and writes it so (`0.0016867999999999998`); rounded to
		/// [#COST_SCALE] decimal places it is the decimal number LiteLLM meant.
		private static @Nullable BigDecimal cost(ChatResponse chunk) {
			return chunk.getMetadata().getUsage().getNativeUsage() instanceof CompletionUsage usage
					&& usage._additionalProperties().get(COST) instanceof JsonValue value
					&& value.asNumber().orElse(null) instanceof Number dollars
							? new BigDecimal(dollars.toString()).setScale(COST_SCALE, RoundingMode.HALF_UP)
									.stripTrailingZeros()
							: null;
		}

	}

}
