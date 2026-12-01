package app.retrofit.chat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import org.springframework.core.io.Resource;

/// The system prompt of a prompt variant: the common part with the part for the tools a question is given (chat ADR
/// 0024). The text is the same for every request of the variant, so it stays a cacheable prefix, and its version is
/// the first 12 hex digits of its SHA-256 (chat ADR 0008): a change to the common part gives every variant a new
/// version, a change to a part its own variant.
record SystemPrompt(String name, String text, String version) {

	/// The line of the common part where the rules of a variant's write tools stand.
	static final String PART = "{{part}}\n";

	/// The common part with `part` in place of its [#PART] line: the prompt of a variant that has write tools.
	static SystemPrompt compose(String name, Resource common, Resource part) {
		return of(name, withPart(common, read(part)));
	}

	/// The common part without its [#PART] line, then `part`: the prompt of the variant that has no write tool.
	static SystemPrompt composeLast(String name, Resource common, Resource part) {
		return of(name, withPart(common, "") + read(part));
	}

	private static String withPart(Resource common, String part) {
		var shared = read(common);
		if (shared.indexOf(PART) < 0 || shared.indexOf(PART) != shared.lastIndexOf(PART)) {
			throw new IllegalStateException("The prompt file " + common.getDescription() + " needs one "
					+ PART.strip() + " line");
		}
		return shared.replace(PART, part);
	}

	private static SystemPrompt of(String name, String text) {
		try {
			var digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
			return new SystemPrompt(name, text, HexFormat.of().formatHex(digest).substring(0, 12));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("Every JVM provides SHA-256", ex);
		}
	}

	private static String read(Resource resource) {
		try {
			return resource.getContentAsString(StandardCharsets.UTF_8);
		}
		catch (IOException ex) {
			throw new UncheckedIOException("The prompt file " + resource.getDescription() + " cannot be read", ex);
		}
	}

}
