package com.luizshop.api.order;

import java.math.BigDecimal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "order_items")
class OrderItem {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "order_id")
	private Order order;

	@Column(nullable = false)
	private Long productId;

	@Column(nullable = false)
	private String title;

	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal unitPrice;

	@Column(nullable = false)
	private int quantity;

	protected OrderItem() {
	}

	OrderItem(Order order, Long productId, String title, BigDecimal unitPrice, int quantity) {
		this.order = order;
		this.productId = productId;
		this.title = title;
		this.unitPrice = unitPrice;
		this.quantity = quantity;
	}

	Long getProductId() {
		return productId;
	}

	String getTitle() {
		return title;
	}

	BigDecimal getUnitPrice() {
		return unitPrice;
	}

	int getQuantity() {
		return quantity;
	}

	BigDecimal getSubtotal() {
		return unitPrice.multiply(BigDecimal.valueOf(quantity));
	}

}
