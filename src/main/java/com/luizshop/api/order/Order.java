package com.luizshop.api.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import org.hibernate.annotations.BatchSize;

@Entity
@Table(name = "orders")
class Order {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false)
	private Long userId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private OrderStatus status = OrderStatus.PENDING;

	@Column(nullable = false, precision = 15, scale = 2)
	private BigDecimal total = BigDecimal.ZERO;

	private String idempotencyKey;

	private byte[] requestHash;

	private String checkoutSessionId;

	@Column(columnDefinition = "text")
	private String checkoutUrl;

	@Column(nullable = false)
	private Instant checkoutExpiresAt;

	@Enumerated(EnumType.STRING)
	@Column(length = 40)
	private PaymentIssue paymentIssue;

	@Column(nullable = false)
	private Instant createdAt;

	private Instant paidAt;

	@OneToMany(mappedBy = "order", cascade = CascadeType.PERSIST)
	@OrderBy("productId")
	@BatchSize(size = 100)
	private List<OrderItem> items = new ArrayList<>();

	protected Order() {
	}

	Order(Long userId, String idempotencyKey, byte[] requestHash, Instant createdAt, Instant checkoutExpiresAt) {
		this.userId = userId;
		this.idempotencyKey = idempotencyKey;
		this.requestHash = requestHash;
		this.createdAt = createdAt;
		this.checkoutExpiresAt = checkoutExpiresAt;
	}

	void addItem(Long productId, String title, BigDecimal unitPrice, int quantity) {
		var item = new OrderItem(this, productId, title, unitPrice, quantity);
		items.add(item);
		total = total.add(item.getSubtotal());
	}

	void attachCheckout(String sessionId, String url) {
		this.checkoutSessionId = sessionId;
		this.checkoutUrl = url;
	}

	void markPaid(Instant now) {
		this.status = OrderStatus.PAID;
		this.paidAt = now;
	}

	void markCanceled() {
		this.status = OrderStatus.CANCELED;
	}

	void releaseIdempotencyKey() {
		this.idempotencyKey = null;
	}

	void registerPaymentIssue(PaymentIssue issue) {
		this.paymentIssue = issue;
	}

	boolean isPending() {
		return status == OrderStatus.PENDING;
	}

	boolean hasCheckout() {
		return checkoutSessionId != null;
	}

	boolean canBePaidAt(Instant now) {
		return isPending() && hasCheckout() && paymentIssue == null && now.isBefore(checkoutExpiresAt);
	}

	SortedMap<Long, Integer> quantities() {
		var quantities = new TreeMap<Long, Integer>();
		items.forEach(item -> quantities.put(item.getProductId(), item.getQuantity()));
		return quantities;
	}

	Long getId() {
		return id;
	}

	OrderStatus getStatus() {
		return status;
	}

	BigDecimal getTotal() {
		return total;
	}

	byte[] getRequestHash() {
		return requestHash;
	}

	String getCheckoutSessionId() {
		return checkoutSessionId;
	}

	String getCheckoutUrl() {
		return checkoutUrl;
	}

	Instant getCheckoutExpiresAt() {
		return checkoutExpiresAt;
	}

	PaymentIssue getPaymentIssue() {
		return paymentIssue;
	}

	Instant getCreatedAt() {
		return createdAt;
	}

	Instant getPaidAt() {
		return paidAt;
	}

	List<OrderItem> getItems() {
		return items;
	}

}
