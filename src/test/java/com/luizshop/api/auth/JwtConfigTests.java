package com.luizshop.api.auth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class JwtConfigTests {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withUserConfiguration(JwtConfig.class);

	@Test
	void failsWithoutSecret() {
		runner.run(context -> assertThat(context).getFailure().rootCause().hasMessageContaining("JWT_SECRET"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "isto não é base64", "Y3VydG8=" })
	void failsWithInvalidSecretWithoutExposingIt(String secret) {
		runner.withPropertyValues("auth.jwt-secret=" + secret).run(context -> {
			var failure = assertThat(context).getFailure().rootCause();
			failure.hasMessageContaining("JWT_SECRET");
			if (!secret.isEmpty()) {
				failure.hasMessageNotContaining(secret);
			}
		});
	}

	@Test
	void startsWithValidSecret() {
		runner.withPropertyValues("auth.jwt-secret=MDEyMzQ1Njc4OTAxMjM0NTY3ODkwMTIzNDU2Nzg5MDE=")
			.run(context -> assertThat(context).hasNotFailed());
	}

}
