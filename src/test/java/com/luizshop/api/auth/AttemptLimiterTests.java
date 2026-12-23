package com.luizshop.api.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import com.luizshop.api.shared.ApiException;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNoException;

class AttemptLimiterTests {

	private final MutableClock clock = new MutableClock();

	private final AttemptLimiter limiter = new AttemptLimiter(clock);

	@Test
	void blocksEmailUntilTheWindowEnds() {
		attempt(AttemptLimiter.MAX_PER_EMAIL, "ip", "a@x.com");

		clock.now = clock.now.plus(Duration.ofMinutes(14));
		assertBlocked("ip", "a@x.com", "60");
		assertThatNoException().isThrownBy(() -> limiter.acquire("ip", "b@x.com"));
		assertThatNoException().isThrownBy(() -> limiter.acquire("outro", "a@x.com"));

		clock.now = clock.now.plus(Duration.ofMinutes(1));
		assertThatNoException().isThrownBy(() -> limiter.acquire("ip", "a@x.com"));
	}

	@Test
	void blocksIpTryingManyEmails() {
		for (int i = 0; i < AttemptLimiter.MAX_PER_IP; i++) {
			limiter.acquire("ip", i + "@x.com");
		}
		assertBlocked("ip", "novo@x.com", "900");
	}

	@Test
	void limitsRegistrationsSeparatelyFromLogins() {
		for (int i = 0; i < AttemptLimiter.MAX_REGISTRATIONS_PER_IP; i++) {
			limiter.acquireRegistration("ip");
		}

		assertThatExceptionOfType(ApiException.class).isThrownBy(() -> limiter.acquireRegistration("ip"))
			.satisfies(ex -> assertThat(ex.getHeaders().getFirst("Retry-After")).isEqualTo("900"));
		assertThatNoException().isThrownBy(() -> limiter.acquireRegistration("outro"));
		assertThatNoException().isThrownBy(() -> limiter.acquire("ip", "a@x.com"));
	}

	@Test
	void successResetsEmailAndRefundsIp() {
		for (int i = 0; i < AttemptLimiter.MAX_PER_IP * 2; i++) {
			limiter.acquire("ip", "a@x.com");
			limiter.succeeded("ip", "a@x.com");
		}
		assertThat(limiter.size()).isZero();
	}

	@Test
	void keepsBoundedSize() {
		for (int i = 0; i < AttemptLimiter.MAX_ENTRIES; i++) {
			limiter.acquire("ip" + i, "a@x.com");
		}
		assertThat(limiter.size()).isEqualTo(AttemptLimiter.MAX_ENTRIES);
	}

	private void attempt(int times, String ip, String email) {
		for (int i = 0; i < times; i++) {
			limiter.acquire(ip, email);
		}
	}

	private void assertBlocked(String ip, String email, String retryAfter) {
		assertThatExceptionOfType(ApiException.class).isThrownBy(() -> limiter.acquire(ip, email)).satisfies(ex -> {
			assertThat(ex.getStatusCode().value()).isEqualTo(429);
			assertThat(ex.getHeaders().getFirst("Retry-After")).isEqualTo(retryAfter);
		});
	}

	private static final class MutableClock extends Clock {

		private Instant now = Instant.parse("2026-01-01T00:00:00Z");

		@Override
		public Instant instant() {
			return now;
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

	}

}
