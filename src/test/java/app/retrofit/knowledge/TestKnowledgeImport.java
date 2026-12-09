package app.retrofit.knowledge;

import org.springframework.context.ApplicationContext;

/// Runs the app's scheduled import now, for the evaluations of other packages, the chat's among them; public for them.
/// A case that resets the demo data deletes the chunks of its tickets (their organizations' cascade), and the next
/// scheduled run may come minutes later: the case runs the import first, which embeds only what the reset deleted.
public final class TestKnowledgeImport {

	private TestKnowledgeImport() {
	}

	/// Returns when the run has ended; it waits for a scheduled run in progress first.
	public static void run(ApplicationContext context) {
		context.getBean(KnowledgeConfiguration.ScheduledImport.class).run();
	}

}
