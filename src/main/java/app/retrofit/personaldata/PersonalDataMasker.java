package app.retrofit.personaldata;

import org.jspecify.annotations.Nullable;

/// Replaces the personal data in a text with the type of each finding, such as `<EMAIL_ADDRESS>`: the chat's traces
/// before they leave the app (chat ADR 0007), and the knowledge base's texts before they are embedded (knowledge ADR
/// 0004). Presidio is the one the app uses; the regular tests replace it with a stub, because they run without
/// Presidio.
public interface PersonalDataMasker {

	/// The text with its personal data replaced, or [MaskingUnavailable] when it cannot be masked now, which is
	/// [MaskerNotAnswering] when the masker did not answer in time and [MaskerAnswered] when it answered with an error.
	String mask(String text);

	/// Names what the masker finds and how it replaces it, and changes whenever that does, so the knowledge base
	/// embeds its texts again rather than keeping vectors of the old masking (knowledge ADR 0004).
	String version();

	/// The text could not be masked, so it must not leave the app. Its constructors, and its subclasses', are public
	/// for the chat's and the knowledge base's tests, which throw them.
	sealed class MaskingUnavailable extends RuntimeException permits MaskerNotAnswering, MaskerAnswered {

		public MaskingUnavailable(String message, @Nullable Throwable cause) {
			super(message, cause);
		}

	}

	/// The masker did not answer in time, so the next text would most likely wait as long for nothing.
	final class MaskerNotAnswering extends MaskingUnavailable {

		public MaskerNotAnswering(String message, @Nullable Throwable cause) {
			super(message, cause);
		}

	}

	/// The masker answered with an HTTP status other than 200.
	final class MaskerAnswered extends MaskingUnavailable {

		private final int status;

		public MaskerAnswered(String message, int status) {
			super(message, null);
			this.status = status;
		}

		public int status() {
			return status;
		}

	}

}
