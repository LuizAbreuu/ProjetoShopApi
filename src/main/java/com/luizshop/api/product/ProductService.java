package com.luizshop.api.product;

import com.luizshop.api.shared.PageResponse;
import com.luizshop.api.shared.ResourceNotFoundException;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ProductService {

	private final ProductRepository products;

	ProductService(ProductRepository products) {
		this.products = products;
	}

	public PageResponse<ProductResponse> findAll(int page, int size) {
		var pageable = PageRequest.of(page, size, Sort.by("id"));
		return PageResponse.from(products.findAll(pageable).map(ProductResponse::from));
	}

	public ProductResponse findById(long id) {
		return products.findById(id)
			.map(ProductResponse::from)
			.orElseThrow(() -> new ResourceNotFoundException("Produto %d não encontrado.".formatted(id)));
	}

}
