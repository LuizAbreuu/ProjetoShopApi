package com.luizshop.api.payment;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("payment")
record PaymentProperties(String stripeSecretKey, String stripeWebhookSecret, String frontendUrl) {

	PaymentProperties {
		stripeSecretKey = clean(stripeSecretKey);
		stripeWebhookSecret = clean(stripeWebhookSecret);
		frontendUrl = clean(frontendUrl).replaceAll("/+$", "");
		if (!stripeSecretKey.isEmpty() && !stripeSecretKey.matches("(sk|rk)_test_.+")) {
			throw new IllegalStateException(
					"STRIPE_SECRET_KEY não é uma chave de teste. Use uma chave que comece com sk_test_.");
		}
	}

	private static String clean(String value) {
		return value == null ? "" : value.strip();
	}

	@Override
	public String toString() {
		return "PaymentProperties[]";
	}

}
