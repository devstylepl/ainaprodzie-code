package app.retrofit.personaldata;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;

import org.springframework.core.io.Resource;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.YAMLException;

/// What the app asks Presidio for, read from `presidio/requests.yaml`: the `analyzer` section, sent with the text
/// added, and the `anonymizer` section, sent with the text and the analyzer's findings added. Only the file's shape is
/// checked here; Presidio judges its own fields, and [PresidioMaskerEval] catches a recognizer that stops finding.
///
/// The file also names the Presidio `release` the app runs against, which no request sends: `compose.yaml` and
/// `PresidioContainers` run it. Its version is the first 12 hex digits of the SHA-256 of the file, comments included,
/// as the chat's system prompt's is (chat ADR 0008), so any change to the requests or to the release gives a new
/// version by itself.
record PresidioRequests(Map<String, Object> analyzer, Map<String, Object> anonymizer, String release,
		String version) {

	static PresidioRequests read(Resource resource) {
		byte[] bytes;
		try {
			bytes = resource.getContentAsByteArray();
		}
		catch (IOException ex) {
			throw new UncheckedIOException("The Presidio requests " + resource + " cannot be read", ex);
		}
		Object file;
		try {
			file = new Yaml().load(new String(bytes, StandardCharsets.UTF_8));
		}
		catch (YAMLException ex) {
			throw new IllegalStateException("The Presidio requests " + resource + " are no valid YAML", ex);
		}
		if (!(file instanceof Map<?, ?> sections)) {
			throw new IllegalStateException("The Presidio requests " + resource + " are no map of sections");
		}
		return new PresidioRequests(section(sections, "analyzer", resource), section(sections, "anonymizer", resource),
				release(sections, resource), version(bytes));
	}

	/// A string, so that YAML cannot read a release such as `2.10` as the number 2.1.
	private static String release(Map<?, ?> sections, Resource resource) {
		if (!(sections.get("release") instanceof String release)) {
			throw new IllegalStateException("The Presidio requests " + resource + " have no string under release");
		}
		return release;
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> section(Map<?, ?> sections, String name, Resource resource) {
		if (!(sections.get(name) instanceof Map<?, ?> section)) {
			throw new IllegalStateException("The Presidio requests " + resource + " have no map under " + name);
		}
		return (Map<String, Object>) section;
	}

	private static String version(byte[] bytes) {
		try {
			var digest = MessageDigest.getInstance("SHA-256").digest(bytes);
			return HexFormat.of().formatHex(digest).substring(0, 12);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("Every JVM provides SHA-256", ex);
		}
	}

}
