package com.luizshop.api.order;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.SortedMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.luizshop.api.order.CheckoutGateway.CheckoutRequest;
import com.luizshop.api.order.CheckoutGateway.CheckoutSession;
import com.luizshop.api.product.ProductResponse;
import com.luizshop.api.product.ProductStock;
import com.luizshop.api.shared.ApiException;
import com.luizshop.api.shared.PageResponse;
import com.luizshop.api.shared.ResourceNotFoundException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Mudanças de estado dos pedidos. Toda mudança bloqueia a linha do pedido antes de olhar o estado, o que
 * garante que o estoque seja devolvido uma única vez.
 */
@Service
public class OrderService {

	/** Depois deste prazo, um pedido sem sessão de pagamento é considerado abandonado por uma queda. */
	static final Duration ABANDONED_AFTER = Duration.ofMinutes(3);

	/**
	 * O Stripe exige no mínimo 30 minutos a partir da criação da sessão, que pode ocorrer até
	 * {@link #ABANDONED_AFTER} depois do pedido. O restante é folga para diferença de relógio.
	 */
	static final Duration CHECKOUT_TTL = Duration.ofMinutes(35);

	private static final String CURRENCY = "brl";

	private static final Logger log = LoggerFactory.getLogger(OrderService.class);

	record ExistingOrder(OrderResponse response, byte[] requestHash, boolean preparing) {
	}

	private final OrderRepository orders;

	private final ProductStock stock;

	private final Clock clock;

	OrderService(OrderRepository orders, ProductStock stock, Clock clock) {
		this.orders = orders;
		this.stock = stock;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public PageResponse<OrderResponse> findAll(long userId, int page, int size) {
		var now = clock.instant();
		var pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
		return PageResponse.from(orders.findByUserId(userId, pageable).map(order -> OrderResponse.from(order, now)));
	}

	@Transactional(readOnly = true)
	public OrderResponse findById(long userId, long id) {
		return orders.findByIdAndUserId(id, userId)
			.map(order -> OrderResponse.from(order, clock.instant()))
			.orElseThrow(() -> new ResourceNotFoundException("Pedido %d não encontrado.".formatted(id)));
	}

	@Transactional(readOnly = true)
	Optional<ExistingOrder> findByIdempotencyKey(long userId, String key) {
		return orders.findByUserIdAndIdempotencyKey(userId, key)
			.map(order -> new ExistingOrder(OrderResponse.from(order, clock.instant()), order.getRequestHash(),
					order.isPending() && !order.hasCheckout()));
	}

	/**
	 * Grava o pedido antes de reservar o estoque: em um clique duplo, a segunda chamada espera na chave de
	 * idempotência, em vez de disputar o estoque com a primeira.
	 */
	@Transactional
	CheckoutRequest create(long userId, SortedMap<Long, Integer> quantities, String idempotencyKey,
			byte[] requestHash) {
		var products = stock.findAll(quantities.keySet())
			.stream()
			.collect(Collectors.toMap(ProductResponse::id, Function.identity()));
		var now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
		var order = new Order(userId, idempotencyKey, requestHash, now, now.plus(CHECKOUT_TTL));
		quantities.forEach((productId, quantity) -> {
			var product = products.get(productId);
			if (product == null) {
				throw new ApiException(HttpStatus.NOT_FOUND, "Produto não encontrado",
						"O produto %d não existe.".formatted(productId))
					.with("productId", productId);
			}
			order.addItem(productId, product.title(), product.price(), quantity);
		});
		orders.saveAndFlush(order);
		stock.reserve(quantities);
		var lines = order.getItems()
			.stream()
			.map(item -> new CheckoutGateway.Line(item.getTitle(), item.getUnitPrice(), item.getQuantity()))
			.toList();
		return new CheckoutRequest(order.getId(), lines, order.getCheckoutExpiresAt());
	}

	/**
	 * @return vazio se o pedido foi cancelado enquanto a sessão era criada
	 */
	@Transactional
	Optional<OrderResponse> attachCheckout(long id, CheckoutSession session) {
		var order = orders.findByIdForUpdate(id).orElseThrow();
		if (!order.isPending()) {
			return Optional.empty();
		}
		order.attachCheckout(session.id(), session.url());
		return Optional.of(OrderResponse.from(order, clock.instant()));
	}

	/**
	 * Cancela um pedido que ficou sem página de pagamento. A chave de idempotência é liberada para que uma nova
	 * tentativa do cliente crie outro pedido.
	 */
	@Transactional
	void cancelWithoutCheckout(long id) {
		var order = orders.findByIdForUpdate(id).orElseThrow();
		if (order.isPending() && !order.hasCheckout()) {
			order.releaseIdempotencyKey();
			cancel(order);
		}
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public void confirmPayment(long id, String sessionId, Long amountInCents, String currency) {
		var order = orders.findByIdForUpdate(id).orElse(null);
		if (order == null) {
			log.error("Pagamento da sessão {} recebido para o pedido inexistente {}", sessionId, id);
			return;
		}
		if (order.getStatus() == OrderStatus.PAID) {
			if (!sessionId.equals(order.getCheckoutSessionId())) {
				registerIssue(order, PaymentIssue.PAYMENT_MISMATCH, sessionId);
			}
			return;
		}
		if (order.getStatus() == OrderStatus.CANCELED) {
			registerIssue(order, PaymentIssue.PAID_AFTER_CANCELLATION, sessionId);
			return;
		}
		if (!sessionId.equals(order.getCheckoutSessionId()) || !CURRENCY.equalsIgnoreCase(currency)
				|| amountInCents == null || amountInCents != toCents(order.getTotal())) {
			registerIssue(order, PaymentIssue.PAYMENT_MISMATCH, sessionId);
			return;
		}
		order.markPaid(clock.instant());
	}

	/**
	 * Não faz nada se o pedido já foi pago ou cancelado, ou se a sessão não é a dele.
	 */
	@Transactional
	public void expireCheckout(long id, String sessionId) {
		orders.findByIdForUpdate(id)
			.filter(order -> order.isPending() && sessionId.equals(order.getCheckoutSessionId()))
			.ifPresent(this::cancel);
	}

	@Transactional(readOnly = true)
	List<Long> findAbandoned() {
		return orders.findAbandonedBefore(clock.instant().minus(ABANDONED_AFTER));
	}

	record OverdueOrder(long id, String sessionId) {
	}

	@Transactional(readOnly = true)
	List<OverdueOrder> findOverdue(Duration margin) {
		Instant before = clock.instant().minus(margin);
		return orders.findOverdueBefore(before)
			.stream()
			.map(order -> new OverdueOrder(order.getId(), order.getCheckoutSessionId()))
			.toList();
	}

	private void cancel(Order order) {
		order.markCanceled();
		stock.release(order.quantities());
	}

	private static void registerIssue(Order order, PaymentIssue issue, String sessionId) {
		log.error("Pagamento da sessão {} exige análise manual no pedido {}: {}", sessionId, order.getId(), issue);
		order.registerPaymentIssue(issue);
	}

	private static long toCents(BigDecimal value) {
		return value.movePointRight(2).longValueExact();
	}

}
