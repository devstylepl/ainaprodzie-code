package app.retrofit.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import app.retrofit.personaldata.PersonalDataMasker;

class FailureLineTests {

	@Test
	void presidiosStatusIsShownWithoutItsMessage() {
		var failure = new PersonalDataMasker.MaskerAnswered("Presidio answered 503 at http://presidio/analyze", 503);

		assertThat(FailureLine.of("Presidio", failure))
				.isEqualTo("Presidio answered 503 (app.retrofit.personaldata.PersonalDataMasker$MaskerAnswered)");
	}

}
