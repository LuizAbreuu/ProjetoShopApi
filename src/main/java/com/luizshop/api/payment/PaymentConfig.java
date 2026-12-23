package com.luizshop.api.payment;

import com.luizshop.api.order.CheckoutGateway;
import com.stripe.StripeClient;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PaymentProperties.class)
class PaymentConfig {

	/**
	 * Sem o segredo do webhook nenhum pagamento seria confirmado, então as duas chaves são necessárias.
	 */
	@Bean
	CheckoutGateway checkoutGateway(PaymentProperties properties) {
		if (properties.stripeSecretKey().isEmpty() || properties.stripeWebhookSecret().isEmpty()) {
			return new UnconfiguredCheckoutGateway();
		}
		var client = StripeClient.builder()
			.setApiKey(properties.stripeSecretKey())
			.setConnectTimeout(5_000)
			.setReadTimeout(15_000)
			.setMaxNetworkRetries(1)
			.build();
		return new StripeCheckoutGateway(client, properties.frontendUrl());
	}

}
