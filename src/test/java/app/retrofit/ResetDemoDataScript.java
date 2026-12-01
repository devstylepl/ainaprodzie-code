package app.retrofit;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import org.testcontainers.containers.PostgreSQLContainer;

/// `scripts/reset-demo-data` run against a test's container instead of the compose one.
public final class ResetDemoDataScript {

	/// The reset's `LOCK TABLE` waits for any transaction left open on those tables, so a run that outlives this fails
	/// instead of hanging the suite.
	private static final long TIMEOUT_SECONDS = 120;

	private ResetDemoDataScript() {
	}

	public static Result run(PostgreSQLContainer<?> postgres) throws IOException, InterruptedException {
		var log = Files.createTempFile("reset-demo-data", ".log");
		try {
			var process = new ProcessBuilder(Path.of("scripts", "reset-demo-data").toAbsolutePath().toString())
					.redirectErrorStream(true)
					.redirectOutput(log.toFile());
			process.environment().put("RESET_DEMO_DATA_PSQL", "docker exec -i %s psql -U %s -d %s"
					.formatted(postgres.getContainerId(), postgres.getUsername(), postgres.getDatabaseName()));
			var started = process.start();
			if (!started.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
				started.destroyForcibly().waitFor();
				throw new IllegalStateException("scripts/reset-demo-data did not finish within " + TIMEOUT_SECONDS
						+ " seconds:\n" + Files.readString(log));
			}
			return new Result(started.exitValue(), Files.readString(log));
		}
		finally {
			Files.deleteIfExists(log);
		}
	}

	public record Result(int exitCode, String output) {
	}

}
