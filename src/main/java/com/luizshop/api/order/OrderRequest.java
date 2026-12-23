package com.luizshop.api.order;

import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;

import com.luizshop.api.shared.ApiException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;

public record OrderRequest(
		@NotEmpty(message = "deve ter pelo menos um item") @Size(max = 50,
				message = "deve ter no máximo 50 itens") List<@NotNull(message = "é obrigatório") @Valid Item> items) {

	static final int MAX_QUANTITY = 10;

	public record Item(
			@NotNull(message = "é obrigatório") @Positive(message = "deve ser maior que 0") Long productId,
			@NotNull(message = "é obrigatória") @Min(value = 1, message = "deve ser maior ou igual a 1") @Max(
					value = MAX_QUANTITY, message = "deve ser menor ou igual a 10") Integer quantity) {
	}

	/**
	 * Une os itens repetidos e aplica o limite por produto à soma deles.
	 */
	SortedMap<Long, Integer> quantities() {
		var quantities = new TreeMap<Long, Integer>();
		items.forEach(item -> quantities.merge(item.productId(), item.quantity(), Integer::sum));
		quantities.forEach((productId, quantity) -> {
			if (quantity > MAX_QUANTITY) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "Quantidade inválida",
						"O limite é de %d unidades por produto.".formatted(MAX_QUANTITY))
					.with("productId", productId);
			}
		});
		return quantities;
	}

}
