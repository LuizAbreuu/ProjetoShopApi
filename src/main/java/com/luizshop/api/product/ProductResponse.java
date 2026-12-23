package com.luizshop.api.product;

import java.math.BigDecimal;

public record ProductResponse(Long id, String title, String description, BigDecimal price, String cover, int stock) {

	static ProductResponse from(Product product) {
		return new ProductResponse(product.getId(), product.getTitle(), product.getDescription(), product.getPrice(),
				product.getCover(), product.getStock());
	}

}
