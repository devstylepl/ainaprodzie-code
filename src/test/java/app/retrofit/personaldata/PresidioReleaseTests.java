package app.retrofit.personaldata;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.yaml.snakeyaml.Yaml;

/// The masker's version covers the Presidio release that `presidio/requests.yaml` names, and [PresidioContainers]
/// runs that release in the evaluations, so the stack of `compose.yaml` must run it too. A new release is written in
/// the file and in `compose.yaml` together.
class PresidioReleaseTests {

	private static final String RELEASE = PresidioRequests.read(new ClassPathResource("presidio/requests.yaml"))
			.release();

	@Test
	void composeRunsTheReleaseOfTheRequestsFile() throws IOException {
		assertThat(composeImage("presidio-analyzer"))
				.isEqualTo("ghcr.io/data-privacy-stack/presidio-analyzer:" + RELEASE);
		assertThat(composeImage("presidio-anonymizer"))
				.isEqualTo("ghcr.io/data-privacy-stack/presidio-anonymizer:" + RELEASE);
	}

	@SuppressWarnings("unchecked")
	private static String composeImage(String service) throws IOException {
		try (Reader compose = Files.newBufferedReader(Path.of("compose.yaml"))) {
			Map<String, Object> file = new Yaml().load(compose);
			var services = (Map<String, Map<String, Object>>) file.get("services");
			return (String) services.get(service).get("image");
		}
	}

}
