package com.luizshop.api.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Página de pagamento hospedada por um provedor externo. As chamadas usam a rede e podem demorar, então não
 * devem ser feitas com transação aberta.
 */
public interface CheckoutGateway {

	record CheckoutRequest(long orderId, List<Line> lines, Instant expiresAt) {
	}

	record Line(String title, BigDecimal unitPrice, int quantity) {
	}

	record CheckoutSession(String id, String url) {
	}

	enum SessionStatus {

		OPEN, COMPLETE, EXPIRED

	}

	/**
	 * Indica se o provedor está configurado.
	 */
	boolean isAvailable();

	CheckoutSession create(CheckoutRequest request);

	void expire(String sessionId);

	SessionStatus status(String sessionId);

}
