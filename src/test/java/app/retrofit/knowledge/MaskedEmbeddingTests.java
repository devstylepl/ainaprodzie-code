package app.retrofit.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import app.retrofit.personaldata.StubPersonalDataMasker;

/// The one way the knowledge base embeds a text (knowledge ADR 0004), over the stubs of Presidio and the embedding
/// model.
class MaskedEmbeddingTests {

	final StubPersonalDataMasker masker = new StubPersonalDataMasker();

	final StubEmbeddingModel model = new StubEmbeddingModel();

	final MaskedEmbedding embedding = new MaskedEmbedding(masker, model, "test-embedding");

	@Test
	void theModelIsSentOnlyTheMaskedTexts() {
		masker.masking("Jan Kowalski");

		var result = embedding.embed(List.of("Escalate to Jan Kowalski.", "Plans and invoices."));

		assertThat(result).isInstanceOfSatisfying(MaskedEmbedding.Embedded.class, embedded -> {
			assertThat(embedded.maskedTexts()).containsExactly("Escalate to <PERSON>.", "Plans and invoices.");
			assertThat(embedded.vectors()).hasSize(2);
		});
		assertThat(model.embedded()).containsExactly("Escalate to <PERSON>.", "Plans and invoices.");
	}

	@Test
	void withoutPresidioNothingIsEmbeddedAndTheFailureNamesPresidio() {
		masker.failing(true);

		assertThatThrownBy(() -> embedding.embed(List.of("Escalate to Jan Kowalski.")))
				.isInstanceOf(KnowledgeUnavailable.class)
				.hasMessage("Presidio failed (app.retrofit.personaldata.PersonalDataMasker$MaskingUnavailable <- "
						+ "java.net.ConnectException)");
		assertThat(model.embedded()).isEmpty();
	}

	/// The stub's 500, as LiteLLM's, echoes the texts it was sent.
	@Test
	void withoutTheModelTheFailureNamesLiteLLMAndItsStatusButNotTheText() {
		model.failing(true);

		assertThatThrownBy(() -> embedding.embed(List.of("Plans and invoices for Jan Kowalski.")))
				.isInstanceOf(KnowledgeUnavailable.class)
				.hasMessage("LiteLLM answered 500 (com.openai.errors.InternalServerException)");
	}

	@Test
	void theVersionChangesWithTheModelAndWithTheMaskingWhileTheModelStaysTheProvidersName() {
		var before = embedding.version();

		masker.version("with Polish names");

		assertThat(embedding.version()).isNotEqualTo(before)
				.isNotEqualTo(new MaskedEmbedding(masker, model, "another-model").version());
		assertThat(embedding.model()).isEqualTo("test-embedding");
	}

	/// LiteLLM answers 400 when its guardrail cannot read Presidio's answer, though no text is at fault, so the next
	/// text would meet the same failure.
	@Test
	void aGuardrailThatCannotAskPresidioIsAnOutage() {
		model.guardrailFailing(true);

		assertThatThrownBy(() -> embedding.embed(List.of("Plans and invoices.")))
				.isInstanceOf(KnowledgeUnavailable.class)
				.hasMessage("LiteLLM answered 400 (com.openai.errors.BadRequestException)");
	}

	@Test
	void aTextTheModelRefusesIsNotAnOutage() {
		model.rejecting("longer than the model takes");

		var result = embedding.embed(List.of("A paragraph longer than the model takes."));

		assertThat(result).isInstanceOfSatisfying(MaskedEmbedding.Refused.class, refused -> assertThat(
				refused.failure()).isEqualTo("LiteLLM answered 400 (com.openai.errors.BadRequestException)"));
	}

}
