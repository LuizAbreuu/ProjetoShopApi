package com.luizshop.api.payment;

import com.luizshop.api.order.CheckoutGateway;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Usado quando as chaves do Stripe não foram definidas.
 */
class UnconfiguredCheckoutGateway implements CheckoutGateway {

	private static final Logger log = LoggerFactory.getLogger(UnconfiguredCheckoutGateway.class);

	UnconfiguredCheckoutGateway() {
		log.warn("STRIPE_SECRET_KEY e STRIPE_WEBHOOK_SECRET não definidas: criar pedidos responderá 503");
	}

	@Override
	public boolean isAvailable() {
		return false;
	}

	@Override
	public CheckoutSession create(CheckoutRequest request) {
		throw new IllegalStateException("Stripe não configurado");
	}

	@Override
	public void expire(String sessionId) {
		throw new IllegalStateException("Stripe não configurado");
	}

	@Override
	public SessionStatus status(String sessionId) {
		throw new IllegalStateException("Stripe não configurado");
	}

}
