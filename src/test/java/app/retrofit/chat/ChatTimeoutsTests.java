package app.retrofit.chat;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNoException;

import java.time.Duration;

import org.junit.jupiter.api.Test;

/// A conversation must not idle away while a proposed action of its last turn still waits for a decision, so the idle
/// timeout is longer than a turn and the time to decide together (chat ADR 0012).
class ChatTimeoutsTests {

	private static final Duration TURN = Duration.ofSeconds(60);

	@Test
	void anIdleTimeoutNoLongerThanATurnAndTheTimeToDecideIsRefused() {
		assertThatIllegalArgumentException().isThrownBy(() -> ChatService.checkTimeouts(TURN, Duration.ofMinutes(16)))
				.withMessageContaining("retrofit.chat.conversation-idle-timeout");
	}

	@Test
	void anIdleTimeoutLongerThanATurnAndTheTimeToDecideIsAccepted() {
		assertThatNoException().isThrownBy(() -> ChatService.checkTimeouts(TURN, Duration.ofMinutes(30)));
	}

}
