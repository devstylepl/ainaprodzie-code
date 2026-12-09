package app.retrofit.chat;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import io.opentelemetry.api.common.AttributeKey;

/// The span attributes that carry the chat's texts, under the GenAI semantic convention names where it has one, and
/// under OpenInference's for the search of the knowledge base (chat ADR 0007, knowledge ADR 0005).
/// [ChatTraceContentFilter] writes a prompt, an answer, a tool's arguments or result, or a search's query or chunks
/// only under one of these, and [MaskingSpanExporter] masks every one of them: a text attribute added here is masked
/// with the others.
enum TraceText {

	INPUT_MESSAGES("gen_ai.input.messages"),

	OUTPUT_MESSAGES("gen_ai.output.messages"),

	TOOL_CALL_ARGUMENTS("gen_ai.tool.call.arguments"),

	TOOL_CALL_RESULT("gen_ai.tool.call.result"),

	/// The typed fields of a proposed action the user confirms (chat ADR 0012), which the GenAI convention has no name
	/// for.
	PROPOSAL_ARGUMENTS("retrofit.chat.proposal.arguments"),

	/// A retriever's query.
	RETRIEVAL_QUERY("input.value");

	static final List<AttributeKey<String>> KEYS = Arrays.stream(values()).map(TraceText::key).toList();

	private static final String DOCUMENTS = "retrieval.documents.";

	private static final String DOCUMENT = ".document.";

	/// The attributes of a retrieved chunk that carry a text, whatever the chunk's index.
	private static final Pattern RETRIEVED_TEXT = Pattern.compile(Pattern.quote(DOCUMENTS) + "\\d+"
			+ Pattern.quote(DOCUMENT) + Arrays.stream(DocumentField.values())
					.filter(DocumentField::isText)
					.map(field -> Pattern.quote(field.attribute))
					.collect(Collectors.joining("|", "(", ")")));

	private final AttributeKey<String> key;

	TraceText(String name) {
		this.key = AttributeKey.stringKey(name);
	}

	AttributeKey<String> key() {
		return key;
	}

	/// The attribute with the field `field` of the retriever's chunk `index`, counted from 0.
	static String retrievedDocument(int index, DocumentField field) {
		return DOCUMENTS + index + DOCUMENT + field.attribute;
	}

	/// Whether the attribute `key` carries a text: one of [#KEYS], or a retrieved chunk's field that is one.
	static boolean isText(AttributeKey<?> key) {
		return KEYS.contains(key) || RETRIEVED_TEXT.matcher(key.getKey()).matches();
	}

	/// The fields of each chunk a retriever found, which OpenInference flattens into one attribute per chunk and
	/// field. Its text and metadata are texts, masked with the others; its id and score are not.
	enum DocumentField {

		ID("id", false), SCORE("score", false), CONTENT("content", true), METADATA("metadata", true);

		private final String attribute;

		private final boolean text;

		DocumentField(String attribute, boolean text) {
			this.attribute = attribute;
			this.text = text;
		}

		boolean isText() {
			return text;
		}

	}

}
