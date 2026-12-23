package com.luizshop.api.payment;

import java.nio.charset.StandardCharsets;
import java.util.Set;

import com.luizshop.api.shared.ApiException;
import com.stripe.exception.EventDataObjectDeserializationException;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.model.Event;
import com.stripe.model.checkout.Session;
import com.stripe.net.Webhook;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Webhooks")
class StripeWebhookController {

	private static final Set<String> HANDLED = Set.of(PaymentEventService.COMPLETED, PaymentEventService.EXPIRED);

	private final PaymentEventService events;

	private final PaymentProperties properties;

	StripeWebhookController(PaymentEventService events, PaymentProperties properties) {
		this.events = events;
		this.properties = properties;
	}

	/**
	 * Recebe os bytes originais: a assinatura cobre o corpo exatamente como foi enviado.
	 */
	@PostMapping("/api/webhooks/stripe")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Recebe os eventos do Stripe",
			description = "Uso exclusivo do Stripe. Exige o cabeçalho Stripe-Signature.")
	@ApiResponse(responseCode = "204", description = "Evento processado, repetido ou ignorado")
	@ApiResponse(responseCode = "400", description = "Assinatura inválida",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "503", description = "Webhook não configurado",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	void receive(@RequestBody byte[] payload,
			@RequestHeader(name = "Stripe-Signature", required = false) String signature) {
		if (properties.stripeWebhookSecret().isEmpty()) {
			throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Pagamento indisponível",
					"O webhook não está configurado neste ambiente.");
		}
		var event = verify(new String(payload, StandardCharsets.UTF_8), signature);
		if (HANDLED.contains(event.getType())) {
			events.process(event.getId(), event.getType(), session(event));
		}
	}

	private Event verify(String payload, String signature) {
		if (signature != null) {
			try {
				return Webhook.constructEvent(payload, signature, properties.stripeWebhookSecret());
			}
			catch (SignatureVerificationException ex) {
				// Responde o mesmo erro de quando não há assinatura.
			}
		}
		throw new ApiException(HttpStatus.BAD_REQUEST, "Assinatura inválida",
				"A assinatura do evento não pôde ser verificada.");
	}

	/**
	 * A versão da API do evento depende da conta e pode diferir da versão do SDK. Os campos usados aqui são os
	 * mesmos entre elas, então a leitura sem conferência de versão é aceitável.
	 */
	private static Session session(Event event) {
		var deserializer = event.getDataObjectDeserializer();
		return (Session) deserializer.getObject().orElseGet(() -> {
			try {
				return deserializer.deserializeUnsafe();
			}
			catch (EventDataObjectDeserializationException ex) {
				throw new IllegalStateException("Evento %s ilegível".formatted(event.getId()), ex);
			}
		});
	}

}
