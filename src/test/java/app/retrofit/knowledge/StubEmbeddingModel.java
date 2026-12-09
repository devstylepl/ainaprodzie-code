package app.retrofit.knowledge;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;

import org.jspecify.annotations.Nullable;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

import com.openai.core.http.Headers;
import com.openai.errors.BadRequestException;
import com.openai.errors.InternalServerException;
import com.openai.models.ErrorObject;

/// An embedding model without a model: each text gets a vector of 768 dimensions derived from its bytes, the same
/// for the same text, unless a test told it which vector a text gets. It records every text it embedded, when told to
/// fails as LiteLLM does when its provider is down, and refuses a request as LiteLLM refuses a text the model does
/// not take. Safe to share with the server's threads, as the regular tests' bean is (see
/// [KnowledgeTestConfiguration]).
final class StubEmbeddingModel implements EmbeddingModel {

	static final int DIMENSIONS = 768;

	private final List<String> embedded = new CopyOnWriteArrayList<>();

	private final Map<String, float[]> answers = new ConcurrentHashMap<>();

	private volatile boolean failing;

	private volatile @Nullable String rejected;

	private volatile boolean guardrailFailing;

	private volatile Runnable beforeEach = () -> {
	};

	/// Answers every request with LiteLLM's 500, whose error message echoes the texts it was sent.
	void failing(boolean failing) {
		this.failing = failing;
	}

	/// Answers a request with a text containing `rejected` with LiteLLM's 400, as for a text over the model's input
	/// limit; `null` takes every text again.
	void rejecting(@Nullable String rejected) {
		this.rejected = rejected;
	}

	/// Answers every request with the 400 LiteLLM answers when its guardrail cannot read Presidio's answer (chat ADR
	/// 0009), with the message a running LiteLLM gave.
	void guardrailFailing(boolean guardrailFailing) {
		this.guardrailFailing = guardrailFailing;
	}

	/// Runs `action` at the start of every request, so a test can read the stored chunks while an import is under way.
	void beforeEach(Runnable action) {
		this.beforeEach = action;
	}

	/// Embeds `text` as `vector` from now on, so a test can place a query among the chunks it stored.
	void answering(String text, float[] vector) {
		answers.put(text, vector);
	}

	/// Every text embedded so far, in order; [#clear()] starts over and forgets the vectors given by [#answering].
	List<String> embedded() {
		return List.copyOf(embedded);
	}

	void clear() {
		embedded.clear();
		answers.clear();
	}

	@Override
	public EmbeddingResponse call(EmbeddingRequest request) {
		beforeEach.run();
		var texts = request.getInstructions();
		if (failing) {
			throw InternalServerException.builder()
					.statusCode(500)
					.headers(Headers.builder().build())
					.error(ErrorObject.builder().message("The provider failed to embed " + texts)
							.type("internal_server_error").code("500").param("input").build())
					.build();
		}
		if (guardrailFailing) {
			throw BadRequestException.builder()
					.headers(Headers.builder().build())
					.error(ErrorObject.builder().message("Presidio analyzer returned invalid response; cannot verify PII "
							+ "when PII protection is configured: HTTP 404 from Presidio analyzer: {\"error\": \"nope\"}")
							.type("invalid_request_error").code("400").param(Optional.empty()).build())
					.build();
		}
		var refused = rejected;
		if (refused != null && texts.stream().anyMatch(text -> text.contains(refused))) {
			throw BadRequestException.builder()
					.headers(Headers.builder().build())
					.error(ErrorObject.builder().message("The input is longer than the model takes")
							.type("invalid_request_error").code("400").param("input").build())
					.build();
		}
		embedded.addAll(texts);
		return new EmbeddingResponse(IntStream.range(0, texts.size())
				.mapToObj(index -> new Embedding(vector(texts.get(index)), index))
				.toList());
	}

	@Override
	public float[] embed(Document document) {
		return embed(document.getText());
	}

	/// A vector of [#DIMENSIONS] with the given leading components and zeros after them.
	static float[] vector(float... leading) {
		var vector = new float[DIMENSIONS];
		System.arraycopy(leading, 0, vector, 0, leading.length);
		return vector;
	}

	private float[] vector(String text) {
		var answer = answers.get(text);
		if (answer != null) {
			return answer;
		}
		var vector = new float[DIMENSIONS];
		var bytes = text.getBytes(StandardCharsets.UTF_8);
		for (var index = 0; index < bytes.length; index++) {
			vector[index % DIMENSIONS] += bytes[index];
		}
		vector[0] += 1;
		return vector;
	}

}
