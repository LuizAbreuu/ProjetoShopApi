package com.luizshop.api.order;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.SortedMap;

import com.luizshop.api.order.CheckoutGateway.CheckoutRequest;
import com.luizshop.api.order.CheckoutGateway.CheckoutSession;
import com.luizshop.api.order.OrderService.ExistingOrder;
import com.luizshop.api.shared.ApiException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Cria o pedido e abre a página de pagamento. Não abre transação: o provedor é chamado entre duas transações
 * curtas do {@link OrderService}.
 */
@Service
class CheckoutService {

	private static final Logger log = LoggerFactory.getLogger(CheckoutService.class);

	record PlacedOrder(OrderResponse order, boolean created) {
	}

	private final OrderService orders;

	private final CheckoutGateway gateway;

	CheckoutService(OrderService orders, CheckoutGateway gateway) {
		this.orders = orders;
		this.gateway = gateway;
	}

	PlacedOrder place(long userId, OrderRequest request, String idempotencyKey) {
		if (!gateway.isAvailable()) {
			throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Pagamento indisponível",
					"O pagamento não está configurado neste ambiente.");
		}
		var quantities = request.quantities();
		if (idempotencyKey == null) {
			return new PlacedOrder(openCheckout(orders.create(userId, quantities, null, null)), true);
		}

		var hash = hash(quantities);
		var existing = orders.findByIdempotencyKey(userId, idempotencyKey);
		if (existing.isPresent()) {
			return replay(existing.get(), hash);
		}
		CheckoutRequest checkout;
		try {
			checkout = orders.create(userId, quantities, idempotencyKey, hash);
		}
		catch (DataIntegrityViolationException ex) {
			// Outra chamada com a mesma chave gravou o pedido depois da consulta acima.
			return replay(orders.findByIdempotencyKey(userId, idempotencyKey).orElseThrow(() -> ex), hash);
		}
		return new PlacedOrder(openCheckout(checkout), true);
	}

	private PlacedOrder replay(ExistingOrder existing, byte[] hash) {
		if (!MessageDigest.isEqual(existing.requestHash(), hash)) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "Chave de idempotência reutilizada",
					"Esta Idempotency-Key já foi usada com outros itens.");
		}
		if (existing.preparing()) {
			var exception = new ApiException(HttpStatus.CONFLICT, "Pedido em processamento",
					"O pedido ainda está sendo criado. Tente novamente com a mesma chave.");
			exception.getHeaders().set(HttpHeaders.RETRY_AFTER, "2");
			throw exception;
		}
		return new PlacedOrder(existing.response(), false);
	}

	private OrderResponse openCheckout(CheckoutRequest request) {
		CheckoutSession session;
		try {
			session = gateway.create(request);
		}
		catch (RuntimeException ex) {
			// Se a sessão chegou a ser criada, ninguém recebeu a URL: ela expira sozinha.
			log.error("Falha ao criar o pagamento do pedido {}", request.orderId(), ex);
			orders.cancelWithoutCheckout(request.orderId());
			throw checkoutFailed();
		}
		return orders.attachCheckout(request.orderId(), session).orElseThrow(() -> {
			expireQuietly(session.id());
			return checkoutFailed();
		});
	}

	private void expireQuietly(String sessionId) {
		try {
			gateway.expire(sessionId);
		}
		catch (RuntimeException ex) {
			log.warn("Não foi possível encerrar a sessão {}", sessionId, ex);
		}
	}

	private static ApiException checkoutFailed() {
		return new ApiException(HttpStatus.BAD_GATEWAY, "Falha no pagamento",
				"Não foi possível iniciar o pagamento. O pedido foi cancelado; tente novamente.");
	}

	private static byte[] hash(SortedMap<Long, Integer> quantities) {
		try {
			return MessageDigest.getInstance("SHA-256")
				.digest(quantities.toString().getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
