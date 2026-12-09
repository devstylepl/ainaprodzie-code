package app.retrofit.personaldata;

import java.nio.file.Path;
import java.time.Duration;

import org.springframework.core.io.ClassPathResource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/// Presidio's analyzer and anonymizer in Testcontainers, at the release `presidio/requests.yaml` names, which the
/// masker's version covers and `compose.yaml` runs too ([PresidioReleaseTests]), for the evaluations of this package,
/// the chat and the knowledge base. Public for the latter two.
public final class PresidioContainers {

	private static final String RELEASE = PresidioRequests.read(new ClassPathResource("presidio/requests.yaml"))
			.release();

	private static final int PORT = 3000;

	private static final String ANALYZER_HOST = "presidio-analyzer";

	private static final String ANONYMIZER_HOST = "presidio-anonymizer";

	private PresidioContainers() {
	}

	/// The analyzer with the recognizers of `presidio/recognizers.yaml` in place of its defaults, the PESEL among them
	/// (chat ADR 0017), as `compose.yaml` mounts them.
	public static GenericContainer<?> analyzer() {
		return presidio("ghcr.io/data-privacy-stack/presidio-analyzer:" + RELEASE)
				.withCopyFileToContainer(MountableFile.forHostPath(Path.of("presidio", "recognizers.yaml")),
						"/app/recognizers.yaml")
				.withEnv("RECOGNIZER_REGISTRY_CONF_FILE", "/app/recognizers.yaml");
	}

	public static GenericContainer<?> anonymizer() {
		return presidio("ghcr.io/data-privacy-stack/presidio-anonymizer:" + RELEASE);
	}

	/// The analyzer on `network`, under its name in `compose.yaml`, where LiteLLM's guardrail asks it (chat ADR 0009).
	public static GenericContainer<?> analyzer(Network network) {
		return analyzer().withNetwork(network).withNetworkAliases(ANALYZER_HOST);
	}

	/// The anonymizer on `network`, under its name in `compose.yaml`.
	public static GenericContainer<?> anonymizer(Network network) {
		return anonymizer().withNetwork(network).withNetworkAliases(ANONYMIZER_HOST);
	}

	/// LiteLLM with what the guardrail of its `config.yaml` needs, as `compose.yaml` gives it: the recognizers, the
	/// guardrail's class, and the Presidio of [#analyzer(Network)] and [#anonymizer(Network)] on `network`.
	public static GenericContainer<?> guarding(GenericContainer<?> litellm, Network network) {
		return litellm
				.withCopyFileToContainer(MountableFile.forHostPath(Path.of("litellm", "presidio-recognizers.json")),
						"/app/presidio-recognizers.json")
				.withCopyFileToContainer(MountableFile.forHostPath(Path.of("litellm", "personal_data_guardrail.py")),
						"/app/personal_data_guardrail.py")
				.withEnv("PRESIDIO_ANALYZER_API_BASE", "http://" + ANALYZER_HOST + ":" + PORT)
				.withEnv("PRESIDIO_ANONYMIZER_API_BASE", "http://" + ANONYMIZER_HOST + ":" + PORT)
				.withNetwork(network);
	}

	/// The base URL of a started container, as `retrofit.presidio` takes it.
	public static String url(GenericContainer<?> container) {
		return "http://" + container.getHost() + ":" + container.getMappedPort(PORT);
	}

	/// Without the control socket, as in compose.yaml: gunicorn 25 in these images starts it in a thread that may hold
	/// stderr's lock when the worker is forked, and the worker then hangs on its first log line.
	private static GenericContainer<?> presidio(String image) {
		return new GenericContainer<>(DockerImageName.parse(image))
				.withEnv("GUNICORN_CMD_ARGS", "--no-control-socket")
				.withExposedPorts(PORT)
				.waitingFor(Wait.forHttp("/health").forStatusCode(200).withStartupTimeout(Duration.ofSeconds(60)));
	}

}
