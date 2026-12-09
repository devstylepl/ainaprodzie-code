package app.retrofit.knowledge;

import java.util.List;
import java.util.Set;

import org.springframework.ai.embedding.EmbeddingModel;

import com.openai.errors.OpenAIServiceException;

import app.retrofit.personaldata.PersonalDataMasker;

/// The one way the knowledge base embeds a text: Presidio masks it first, so an unmasked text is never embedded, and
/// every vector names the model that made it (knowledge ADR 0004).
final class MaskedEmbedding {

	/// Bad request, content too large and unprocessable content: what LiteLLM answers for a text the model refuses.
	private static final Set<Integer> REFUSED_TEXT = Set.of(400, 413, 422);

	/// What LiteLLM's 400 says when its guardrail cannot read Presidio's answer (chat ADR 0009): no text is at fault.
	private static final String GUARDRAIL_FAILED = "Presidio analyzer returned invalid response";

	private static final String PRESIDIO = "Presidio";

	private static final String LITELLM = "LiteLLM";

	private final PersonalDataMasker masker;

	private final EmbeddingModel embeddingModel;

	private final String model;

	/// `model` is the provider model behind the embedding alias, because LiteLLM reports only the alias.
	MaskedEmbedding(PersonalDataMasker masker, EmbeddingModel embeddingModel, String model) {
		this.masker = masker;
		this.embeddingModel = embeddingModel;
		this.model = model;
	}

	/// The provider model, which every stored chunk names and a search compares only with. A change to the masking
	/// leaves it as it is, because a vector of the old masking still lies in the same space.
	String model() {
		return model;
	}

	/// Changes with the model and with the masking, so a source whose content hash takes it in is embedded again
	/// after either changes.
	String version() {
		return model + "\u0000" + masker.version();
	}

	Result embed(List<String> texts) {
		List<String> maskedTexts;
		try {
			maskedTexts = texts.stream().map(masker::mask).toList();
		}
		catch (RuntimeException ex) {
			throw new KnowledgeUnavailable(PRESIDIO, ex);
		}
		try {
			return new Embedded(maskedTexts, embeddingModel.embed(maskedTexts));
		}
		catch (RuntimeException ex) {
			if (refusesTheText(ex)) {
				return new Refused(ex);
			}
			throw new KnowledgeUnavailable(LITELLM, ex);
		}
	}

	/// The model refused the request for the text it was sent, such as a paragraph over its input limit: another
	/// text may still be taken. Anything else, an unreachable or failing LiteLLM, a guardrail that cannot ask Presidio,
	/// a timeout or a rate limit, is an outage that every later text would meet too.
	private static boolean refusesTheText(RuntimeException ex) {
		return ex instanceof OpenAIServiceException service && REFUSED_TEXT.contains(service.statusCode())
				&& !String.valueOf(service.getMessage()).contains(GUARDRAIL_FAILED);
	}

	sealed interface Result {
	}

	/// Each text as it was masked and embedded, with its vector, in the order of the texts.
	record Embedded(List<String> maskedTexts, List<float[]> vectors) implements Result {
	}

	/// The model refused the texts it was sent, so none of them was embedded.
	record Refused(RuntimeException cause) implements Result {

		/// The refusal as a [FailureLine], which never shows the texts.
		String failure() {
			return FailureLine.of(LITELLM, cause);
		}

		/// The refusal as an outage, for a caller that has no other text to go on with, such as a search.
		KnowledgeUnavailable unavailable() {
			return new KnowledgeUnavailable(LITELLM, cause);
		}

	}

}
