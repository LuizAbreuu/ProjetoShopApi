package com.luizshop.api.payment;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import com.luizshop.api.order.CheckoutGateway.CheckoutRequest;
import com.luizshop.api.order.CheckoutGateway.CheckoutSession;
import com.luizshop.api.order.CheckoutGateway.Line;
import com.luizshop.api.order.CheckoutGateway.SessionStatus;
import com.stripe.StripeClient;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * Confere o que é enviado ao Stripe usando um servidor HTTP local no lugar dele.
 */
class StripeCheckoutGatewayTests {

	private static final CheckoutRequest REQUEST = new CheckoutRequest(7,
			List.of(new Line("Teclado & mouse", new BigDecimal("199.99"), 2), new Line("Cabo", new BigDecimal("10.00"), 1)),
			Instant.ofEpochSecond(1_800_000_000));

	private HttpServer server;

	private StripeCheckoutGateway gateway;

	private int status = 200;

	private String response;

	private String requestLine;

	private String body;

	private String idempotencyKey;

	@BeforeEach
	void startServer() throws IOException {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", exchange -> {
			requestLine = exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath();
			idempotencyKey = exchange.getRequestHeaders().getFirst("Idempotency-Key");
			body = URLDecoder.decode(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8),
					StandardCharsets.UTF_8);
			var bytes = response.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(status, bytes.length);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		});
		server.start();
		var client = StripeClient.builder()
			.setApiKey("sk_test_local")
			.setMaxNetworkRetries(0)
			.setApiBase("http://localhost:" + server.getAddress().getPort())
			.build();
		gateway = new StripeCheckoutGateway(client, "https://loja.example.com");
	}

	@AfterEach
	void stopServer() {
		server.stop(0);
	}

	@Test
	void createsCardOnlySessionInReais() {
		response = """
				{"id": "cs_test_1", "object": "checkout.session", "url": "https://checkout.stripe.com/c/1"}""";

		assertThat(gateway.create(REQUEST)).isEqualTo(new CheckoutSession("cs_test_1", "https://checkout.stripe.com/c/1"));

		assertThat(requestLine).isEqualTo("POST /v1/checkout/sessions");
		assertThat(idempotencyKey).isEqualTo("luizshop-order-7-1800000000");
		assertThat(body).contains("mode=payment", "allowed_payment_method_types[0]=card",
				"adaptive_pricing[enabled]=false", "client_reference_id=7", "expires_at=1800000000",
				"success_url=https://loja.example.com/orders/7?checkout=success",
				"cancel_url=https://loja.example.com/orders/7?checkout=canceled",
				"line_items[0][price_data][currency]=brl", "line_items[0][price_data][unit_amount]=19999",
				"line_items[0][price_data][product_data][name]=Teclado & mouse", "line_items[0][quantity]=2",
				"line_items[1][price_data][unit_amount]=1000");
	}

	@Test
	void readsStatusAndExpires() {
		response = """
				{"id": "cs_test_1", "object": "checkout.session", "status": "expired"}""";

		assertThat(gateway.status("cs_test_1")).isEqualTo(SessionStatus.EXPIRED);
		assertThat(requestLine).isEqualTo("GET /v1/checkout/sessions/cs_test_1");
		gateway.expire("cs_test_1");
		assertThat(requestLine).isEqualTo("POST /v1/checkout/sessions/cs_test_1/expire");
	}

	@Test
	void translatesStripeErrors() {
		status = 400;
		response = """
				{"error": {"type": "invalid_request_error", "message": "inválido"}}""";

		assertThatIllegalStateException().isThrownBy(() -> gateway.create(REQUEST));
	}

}
