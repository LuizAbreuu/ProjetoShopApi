package com.luizshop.api.product;

import com.luizshop.api.shared.PageResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;

import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/products", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Produtos", description = "Catálogo de produtos")
class ProductController {

	private final ProductService service;

	ProductController(ProductService service) {
		this.service = service;
	}

	@GetMapping
	@Operation(summary = "Lista os produtos, ordenados por id")
	@ApiResponse(responseCode = "200", description = "Página de produtos")
	@ApiResponse(responseCode = "400", description = "Parâmetros inválidos",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	PageResponse<ProductResponse> findAll(
			@RequestParam(defaultValue = "0") @Min(value = 0, message = "deve ser maior ou igual a 0") @Max(
					value = 100_000, message = "deve ser menor ou igual a 100000") int page,
			@RequestParam(defaultValue = "12") @Min(value = 1, message = "deve ser maior ou igual a 1") @Max(
					value = 100, message = "deve ser menor ou igual a 100") int size) {
		return service.findAll(page, size);
	}

	@GetMapping("/{id}")
	@Operation(summary = "Busca um produto pelo id")
	@ApiResponse(responseCode = "200", description = "Produto encontrado")
	@ApiResponse(responseCode = "400", description = "Id inválido",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "Produto não encontrado",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	ProductResponse findById(@PathVariable @Positive(message = "deve ser maior que 0") long id) {
		return service.findById(id);
	}

}
