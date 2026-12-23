package com.luizshop.api.order;

import java.net.URI;

import com.luizshop.api.shared.OpenApiConfig;
import com.luizshop.api.shared.PageResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/orders", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Pedidos", description = "Pedidos do usuário autenticado")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@ApiResponse(responseCode = "401", description = "Access token ausente, expirado ou inválido",
		content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
				schema = @Schema(implementation = ProblemDetail.class)))
class OrderController {

	private final CheckoutService checkout;

	private final OrderService orders;

	OrderController(CheckoutService checkout, OrderService orders) {
		this.checkout = checkout;
		this.orders = orders;
	}

	@PostMapping
	@Operation(summary = "Cria um pedido, reserva o estoque e abre a página de pagamento",
			description = "Nome, preço e total vêm do catálogo. O cliente deve ser enviado para checkoutUrl.")
	@ApiResponse(responseCode = "201", description = "Pedido criado")
	@ApiResponse(responseCode = "200", description = "Pedido já criado com a mesma Idempotency-Key")
	@ApiResponse(responseCode = "400", description = "Itens ou Idempotency-Key inválidos",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "Produto inexistente; veja productId",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409",
			description = "Estoque insuficiente (veja productId) ou pedido em processamento (veja Retry-After)",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "422", description = "Idempotency-Key já usada com outros itens",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "502", description = "Falha no Stripe; o pedido foi cancelado",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "503", description = "Pagamento não configurado",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	ResponseEntity<OrderResponse> create(@AuthenticationPrincipal Jwt jwt,
			@Parameter(description = "Identifica a tentativa de compra; repita o valor ao tentar de novo") @RequestHeader(
					name = "Idempotency-Key", required = false) @Pattern(regexp = "[\\x21-\\x7E]{1,255}",
							message = "deve ter de 1 a 255 caracteres ASCII, sem espaços") String idempotencyKey,
			@Valid @RequestBody OrderRequest request) {
		var placed = checkout.place(userId(jwt), request, idempotencyKey);
		return placed.created()
				? ResponseEntity.created(URI.create("/api/orders/" + placed.order().id())).body(placed.order())
				: ResponseEntity.ok(placed.order());
	}

	@GetMapping
	@Operation(summary = "Lista os pedidos do usuário, do mais recente ao mais antigo")
	@ApiResponse(responseCode = "200", description = "Página de pedidos")
	PageResponse<OrderResponse> findAll(@AuthenticationPrincipal Jwt jwt,
			@RequestParam(defaultValue = "0") @Min(value = 0, message = "deve ser maior ou igual a 0") @Max(
					value = 100_000, message = "deve ser menor ou igual a 100000") int page,
			@RequestParam(defaultValue = "12") @Min(value = 1, message = "deve ser maior ou igual a 1") @Max(
					value = 100, message = "deve ser menor ou igual a 100") int size) {
		return orders.findAll(userId(jwt), page, size);
	}

	@GetMapping("/{id}")
	@Operation(summary = "Busca um pedido do usuário",
			description = "Enquanto o pedido pode ser pago, checkoutUrl permite retomar o pagamento.")
	@ApiResponse(responseCode = "200", description = "Pedido encontrado")
	@ApiResponse(responseCode = "404", description = "Pedido inexistente ou de outro usuário",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	OrderResponse findById(@AuthenticationPrincipal Jwt jwt,
			@PathVariable @Positive(message = "deve ser maior que 0") long id) {
		return orders.findById(userId(jwt), id);
	}

	private static long userId(Jwt jwt) {
		return Long.parseLong(jwt.getSubject());
	}

}
