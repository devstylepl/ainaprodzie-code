package app.retrofit.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import app.retrofit.knowledge.Source.Section;

class SourceTests {

	/// The hash the stored chunks carry: when it moves, every participant's next import embeds the whole corpus again.
	@Test
	void theContentHashOfAnUnchangedSourceStaysTheStoredOne() {
		var source = new Source(SourceKind.ARTICLE, "sla-acme",
				new Visibility.Organization(UUID.fromString("7d3e1c52-0f6a-4b8e-9c21-5a4f3b2e1d00")), "SLA for Acme",
				"Contracts", LocalDate.of(2026, 10, 1),
				List.of(new Section(List.of(), "Four hours."), new Section(List.of("Escalation"), "Call support.")));

		assertThat(source.contentHash("text-embedding-004/presidio-1"))
				.isEqualTo("b0fe250061d81d8af10ddae4a2020aa8b210fd49e8762182874fbd8999b544a2");
	}

}
