package com.luizshop.api.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * @param checkoutUrl página de pagamento, presente só enquanto o pedido pode ser pago
 * @param paymentIssue preenchido quando um pagamento recebido exige análise manual
 */
public record OrderResponse(Long id, OrderStatus status, BigDecimal total, List<Item> items, Instant createdAt,
		Instant paidAt, String checkoutUrl, Instant checkoutExpiresAt, PaymentIssue paymentIssue) {

	public record Item(Long productId, String title, BigDecimal unitPrice, int quantity, BigDecimal subtotal) {

		private static Item from(OrderItem item) {
			return new Item(item.getProductId(), item.getTitle(), item.getUnitPrice(), item.getQuantity(),
					item.getSubtotal());
		}

	}

	static OrderResponse from(Order order, Instant now) {
		return new OrderResponse(order.getId(), order.getStatus(), order.getTotal(),
				order.getItems().stream().map(Item::from).toList(), order.getCreatedAt(), order.getPaidAt(),
				order.canBePaidAt(now) ? order.getCheckoutUrl() : null, order.getCheckoutExpiresAt(),
				order.getPaymentIssue());
	}

}
