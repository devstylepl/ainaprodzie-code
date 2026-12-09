package app.retrofit.knowledge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.OptionalInt;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import com.openai.errors.OpenAIServiceException;

import app.retrofit.personaldata.PersonalDataMasker;

/// A failure of a service the knowledge base embeds through, as [MaskedEmbedding] reports it and the import logs it:
/// the service, its HTTP status where it answered one, and the class of every cause in the chain, such as
/// `LiteLLM answered 500 (com.openai.errors.InternalServerException)`.
///
/// No exception message and no response body, because either can carry text a user wrote or an AI service echoed:
/// LiteLLM's error body quotes the texts it was sent, and a ticket's text is a customer's. The chat follows the same
/// rule for its own failures (R14 of the chat's spec). No stack trace either: the line names the service to look at.
final class FailureLine {

	private FailureLine() {
	}

	/// `service` is the one the failing stage called, such as `Presidio` for masking, rather than one guessed from the
	/// failure's class.
	static String of(String service, Throwable failure) {
		var chain = chain(failure);
		var status = chain.stream().map(FailureLine::status).flatMapToInt(OptionalInt::stream).findFirst();
		var classes = chain.stream().map(cause -> cause.getClass().getName()).collect(Collectors.joining(" <- "));
		return service + (status.isPresent() ? " answered " + status.getAsInt() : " failed") + " (" + classes + ")";
	}

	private static List<Throwable> chain(Throwable failure) {
		var chain = new ArrayList<Throwable>();
		var seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
		for (@Nullable Throwable cause = failure; cause != null && seen.add(cause); cause = cause.getCause()) {
			chain.add(cause);
		}
		return chain;
	}

	private static OptionalInt status(Throwable cause) {
		return switch (cause) {
			case OpenAIServiceException service -> OptionalInt.of(service.statusCode());
			case PersonalDataMasker.MaskerAnswered answered -> OptionalInt.of(answered.status());
			default -> OptionalInt.empty();
		};
	}

}
