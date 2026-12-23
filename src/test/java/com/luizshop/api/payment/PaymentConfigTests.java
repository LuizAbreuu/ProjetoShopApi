package com.luizshop.api.payment;

import com.luizshop.api.order.CheckoutGateway;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentConfigTests {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withUserConfiguration(PaymentConfig.class);

	@ParameterizedTest
	@CsvSource({ "'', ''", "sk_test_x, ''", "'', whsec_x" })
	void startsUnavailableWithoutBothKeys(String key, String webhookSecret) {
		runner.withPropertyValues("payment.stripe-secret-key=" + key, "payment.stripe-webhook-secret=" + webhookSecret)
			.run(context -> assertThat(context.getBean(CheckoutGateway.class).isAvailable()).isFalse());
	}

	@Test
	void isAvailableWithTestKeys() {
		runner.withPropertyValues("payment.stripe-secret-key=sk_test_x", "payment.stripe-webhook-secret=whsec_x")
			.run(context -> assertThat(context.getBean(CheckoutGateway.class).isAvailable()).isTrue());
	}

	@ParameterizedTest
	@ValueSource(strings = { "sk_live_segredo", "rk_live_segredo", "pk_test_segredo", "segredo" })
	void refusesKeysThatAreNotForTestingWithoutExposingThem(String key) {
		runner.withPropertyValues("payment.stripe-secret-key=" + key)
			.run(context -> assertThat(context).getFailure()
				.rootCause()
				.hasMessageContaining("STRIPE_SECRET_KEY")
				.hasMessageNotContaining(key));
	}

}
