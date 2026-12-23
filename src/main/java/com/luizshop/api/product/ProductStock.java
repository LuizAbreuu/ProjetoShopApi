package com.luizshop.api.product;

import java.util.Collection;
import java.util.List;
import java.util.SortedMap;

import com.luizshop.api.shared.ApiException;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reserva e devolução de estoque, sempre dentro da transação do pedido. Os mapas são ordenados por id do
 * produto para que transações simultâneas bloqueiem as linhas na mesma ordem, sem deadlock.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class ProductStock {

	private final ProductRepository products;

	ProductStock(ProductRepository products) {
		this.products = products;
	}

	public List<ProductResponse> findAll(Collection<Long> ids) {
		return products.findAllById(ids).stream().map(ProductResponse::from).toList();
	}

	public void reserve(SortedMap<Long, Integer> quantities) {
		quantities.forEach((id, quantity) -> {
			if (products.reserve(id, quantity) == 0) {
				throw new ApiException(HttpStatus.CONFLICT, "Estoque insuficiente",
						"Não há estoque suficiente do produto %d.".formatted(id))
					.with("productId", id);
			}
		});
	}

	public void release(SortedMap<Long, Integer> quantities) {
		quantities.forEach(products::release);
	}

}
