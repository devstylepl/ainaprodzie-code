package app.retrofit.personaldata;

import java.net.ConnectException;

import org.jspecify.annotations.Nullable;

/// Leaves a text as it is but for the one word it is told to mask, or fails as an unreachable Presidio would, because
/// the regular tests run without Presidio. Safe to share with the server's threads, as the regular tests' bean is (see
/// [PersonalDataTestConfiguration]).
///
/// Public for the chat's and the knowledge base's tests.
public final class StubPersonalDataMasker implements PersonalDataMasker {

	public static final String MASKED = "<PERSON>";

	private static final String VERSION = "stub";

	private volatile boolean failing;

	private volatile @Nullable String personalData;

	private volatile String version = VERSION;

	public void failing(boolean failing) {
		this.failing = failing;
	}

	/// Replaces `personalData` with [#MASKED] in every text, or nothing when it is `null`.
	public void masking(@Nullable String personalData) {
		this.personalData = personalData;
	}

	/// Reports `version` from now on, as Presidio does after a change to its masking.
	public void version(String version) {
		this.version = version;
	}

	/// Masks nothing, fails no more and reports its first version, as a fresh stub does. The regular tests
	/// share one, so a suite that changes it resets it after each test.
	public void reset() {
		failing = false;
		personalData = null;
		version = VERSION;
	}

	@Override
	public String mask(String text) {
		if (failing) {
			throw unreachable();
		}
		var word = personalData;
		return word == null ? text : text.replace(word, MASKED);
	}

	@Override
	public String version() {
		return version;
	}

	private static MaskingUnavailable unreachable() {
		return new MaskingUnavailable("Presidio could not be read", new ConnectException("Connection refused"));
	}

}
