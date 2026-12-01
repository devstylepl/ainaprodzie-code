package app.retrofit;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;

/// The regular tests' `Clock`: the application's clock moved on by what a test shifts it, so a test sees what happens
/// once time has passed. A test that shifts it resets it after itself.
///
/// A plain `@Configuration` found by component scanning, so every suite shares it without changing the context key.
public final class ShiftableClock extends Clock {

	private final Clock clock;

	private volatile Duration shift = Duration.ZERO;

	public ShiftableClock(Clock clock) {
		this.clock = clock;
	}

	public void shift(Duration duration) {
		shift = shift.plus(duration);
	}

	public void reset() {
		shift = Duration.ZERO;
	}

	@Override
	public ZoneId getZone() {
		return clock.getZone();
	}

	@Override
	public Clock withZone(ZoneId zone) {
		throw new UnsupportedOperationException("The application reads instants in its clock's zone");
	}

	@Override
	public Instant instant() {
		return clock.instant().plus(shift);
	}

	@Configuration(proxyBeanMethods = false)
	@Profile("test")
	static class ShiftableClockConfiguration {

		@Bean
		@Primary
		ShiftableClock shiftableClock(@Qualifier("clock") Clock clock) {
			return new ShiftableClock(clock);
		}

	}

}
