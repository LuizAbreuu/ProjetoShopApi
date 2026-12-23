package com.luizshop.api.order;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.jayway.jsonpath.JsonPath;
import com.luizshop.api.TestcontainersConfiguration;
import com.luizshop.api.order.CheckoutGateway.CheckoutRequest;
import com.luizshop.api.order.CheckoutGateway.CheckoutSession;
import com.luizshop.api.order.CheckoutGateway.SessionStatus;
import com.stripe.net.Webhook;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willReturn;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Pedidos, estoque e webhook em PostgreSQL real, com o provedor de pagamento simulado.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class OrderApiIT {

	private static final String WEBHOOK_SECRET = "segredo-de-webhook-dos-testes";

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JwtEncoder jwtEncoder;

	@Autowired
	private OrderService orders;

	@Autowired
	private OrderRecovery recovery;

	@MockitoBean
	private CheckoutGateway gateway;

	private String token;

	private long product;

	@BeforeEach
	void prepare() {
		token = newUserToken();
		product = newProduct("100.10", 5);
		given(gateway.isAvailable()).willReturn(true);
		given(gateway.create(any())).willAnswer(call -> {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
			var id = call.<CheckoutRequest>getArgument(0).orderId();
			return new CheckoutSession("cs_" + id, "https://checkout.example.com/" + id);
		});
	}

	// Criação

	@Test
	void createsOrderWithCatalogPricesIgnoringTheClient() {
		var other = newProduct("0.05", 3);

		var result = post(token, null, """
				{"total": 1, "items": [
				  {"productId": %d, "quantity": 1, "price": 0.01, "unitPrice": 0.01, "title": "Falso"},
				  {"productId": %d, "quantity": 3},
				  {"productId": %d, "quantity": 1}
				]}""".formatted(product, other, product));

		var json = assertThat(result).hasStatus(201).bodyJson();
		json.extractingPath("$.status").isEqualTo("PENDING");
		json.extractingPath("$.total").isEqualTo(200.35);
		json.extractingPath("$.items.length()").isEqualTo(2);
		json.extractingPath("$.items[0].title").isEqualTo("Produto");
		json.extractingPath("$.items[0].unitPrice").isEqualTo(100.1);
		json.extractingPath("$.items[0].quantity").isEqualTo(2);
		json.extractingPath("$.items[1].subtotal").isEqualTo(0.15);
		json.extractingPath("$.checkoutUrl").isEqualTo("https://checkout.example.com/" + id(result));
		assertThat(result.getResponse().getHeader("Location")).isEqualTo("/api/orders/" + id(result));
		assertThat(stockOf(product)).isEqualTo(3);
		assertThat(stockOf(other)).isZero();
	}

	@Test
	void expiresCheckoutAtLeastThirtyMinutesAfterTheLastMomentItCanBeCreated() {
		assertThat(OrderService.CHECKOUT_TTL.minus(OrderService.ABANDONED_AFTER).toMinutes()).isGreaterThan(30);
	}

	@Test
	void keepsPurchasePriceWhenTheProductChanges() {
		var id = id(order(token, null, product, 1));
		jdbc.update("UPDATE products SET price = 1, title = 'Outro' WHERE id = ?", product);

		var json = assertThat(get(token, "/api/orders/" + id)).hasStatusOk().bodyJson();
		json.extractingPath("$.total").isEqualTo(100.1);
		json.extractingPath("$.items[0].title").isEqualTo("Produto");
	}

	@Test
	void rejectsOrderWithoutStockReservingNothing() {
		var other = newProduct("10.00", 1);

		var result = post(token, null, """
				{"items": [{"productId": %d, "quantity": 1}, {"productId": %d, "quantity": 2}]}"""
			.formatted(product, other));

		assertProblem(result, 409, "Estoque insuficiente");
		assertThat(result).bodyJson().extractingPath("$.productId").isEqualTo((int) other);
		assertThat(stockOf(product)).isEqualTo(5);
		assertThat(count("orders WHERE user_id = " + userId(token))).isZero();
		verify(gateway, never()).create(any());
	}

	@Test
	void sellsTheLastUnitOnlyOnce() throws Exception {
		jdbc.update("UPDATE products SET stock = 1 WHERE id = ?", product);
		var otherToken = newUserToken();

		var results = simultaneously(List.of(() -> order(token, null, product, 1),
				() -> order(otherToken, null, product, 1)));

		assertThat(statuses(results)).containsExactlyInAnyOrder(201, 409);
		assertThat(stockOf(product)).isZero();
	}

	@Test
	void doesNotDeadlockWhenOrdersListProductsInOppositeOrder() throws Exception {
		var other = newProduct("10.00", 100);
		jdbc.update("UPDATE products SET stock = 100 WHERE id = ?", product);
		var body = "{\"items\": [{\"productId\": %d, \"quantity\": 1}, {\"productId\": %d, \"quantity\": 1}]}";
		var calls = new ArrayList<Callable<MvcTestResult>>();
		for (int i = 0; i < 4; i++) {
			calls.add(() -> post(token, null, body.formatted(product, other)));
			calls.add(() -> post(token, null, body.formatted(other, product)));
		}

		assertThat(statuses(simultaneously(calls))).containsOnly(201);
		assertThat(stockOf(product)).isEqualTo(92);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "{} | items", "{\"items\": []} | items", "{\"items\": [null]} | items[0]",
			"{\"items\": [{\"quantity\": 1}]} | items[0].productId",
			"{\"items\": [{\"productId\": 1, \"quantity\": 0}]} | items[0].quantity",
			"{\"items\": [{\"productId\": 1, \"quantity\": 11}]} | items[0].quantity" })
	void validatesItems(String body, String field) {
		var result = post(token, "chave", body);

		assertProblem(result, 400, "Parâmetros inválidos");
		assertThat(result).bodyJson().extractingPath("$.errors[0].name").isEqualTo(field);
	}

	@Test
	void validatesSumOfRepeatedItemsUnknownProductAndKey() {
		var repeated = post(token, null, """
				{"items": [{"productId": %d, "quantity": 6}, {"productId": %d, "quantity": 5}]}"""
			.formatted(product, product));
		assertProblem(repeated, 400, "Quantidade inválida");
		assertProblem(order(token, null, 999_999, 1), 404, "Produto não encontrado");
		assertProblem(order(token, "com espaço", product, 1), 400, "Parâmetros inválidos");
		assertProblem(order(token, "x".repeat(256), product, 1), 400, "Parâmetros inválidos");
		assertThat(stockOf(product)).isEqualTo(5);
	}

	// Idempotência

	@Test
	void createsOneOrderOnDoubleClick() throws Exception {
		jdbc.update("UPDATE products SET stock = 1 WHERE id = ?", product);
		Callable<MvcTestResult> click = () -> order(token, "clique", product, 1);

		var results = simultaneously(List.of(click, click, click, click));

		assertThat(statuses(results)).containsOnlyOnce(201).allMatch(status -> List.of(200, 201, 409).contains(status));
		results.stream()
			.filter(result -> result.getResponse().getStatus() == 409)
			.forEach(result -> assertProblem(result, 409, "Pedido em processamento"));
		assertThat(count("orders WHERE user_id = " + userId(token))).isEqualTo(1);
		assertThat(stockOf(product)).isZero();
		verify(gateway, times(1)).create(any());
	}

	@Test
	void replaysSameKeyAndRejectsDifferentBody() {
		var first = order(token, "chave", product, 2);

		var replay = post(token, "chave", """
				{"items": [{"productId": %d, "quantity": 1}, {"productId": %d, "quantity": 1}]}"""
			.formatted(product, product));

		assertThat(replay).hasStatus(200);
		assertThat(body(replay)).isEqualTo(body(first));
		assertProblem(order(token, "chave", product, 1), 422, "Chave de idempotência reutilizada");
		assertThat(order(newUserToken(), "chave", product, 1)).hasStatus(201);
		assertThat(stockOf(product)).isEqualTo(2);
	}

	// Falhas do provedor

	@Test
	void cancelsAndRestoresStockWhenTheProviderFails() {
		willThrow(new IllegalStateException("fora do ar")).given(gateway).create(any());

		assertProblem(order(token, "chave", product, 2), 502, "Falha no pagamento");

		assertThat(stockOf(product)).isEqualTo(5);
		assertThat(get(token, "/api/orders")).bodyJson().extractingPath("$.content[0].status").isEqualTo("CANCELED");

		willReturn(new CheckoutSession("cs_nova", "https://checkout.example.com/nova")).given(gateway).create(any());
		assertThat(order(token, "chave", product, 2)).hasStatus(201);
		assertThat(stockOf(product)).isEqualTo(3);
	}

	@Test
	void createsNothingWhenPaymentIsNotConfigured() {
		given(gateway.isAvailable()).willReturn(false);

		assertProblem(order(token, null, product, 1), 503, "Pagamento indisponível");

		assertThat(stockOf(product)).isEqualTo(5);
		assertThat(mvc.get().uri("/api/products")).hasStatusOk();
	}

	@Test
	void closesSessionWhenTheOrderWasCanceledMeanwhile() {
		willAnswer(call -> {
			orders.cancelWithoutCheckout(call.<CheckoutRequest>getArgument(0).orderId());
			return new CheckoutSession("cs_tardia", "https://checkout.example.com/tardia");
		}).given(gateway).create(any());

		assertProblem(order(token, null, product, 1), 502, "Falha no pagamento");

		verify(gateway).expire("cs_tardia");
		assertThat(stockOf(product)).isEqualTo(5);
	}

	// Consulta

	@Test
	void showsOnlyOwnOrders() {
		var first = id(order(token, null, product, 1));
		var second = id(order(token, null, product, 1));
		var otherToken = newUserToken();

		var list = assertThat(get(token, "/api/orders?size=1")).hasStatusOk().bodyJson();
		list.extractingPath("$.content[*].id").asArray().containsExactly((int) second);
		list.extractingPath("$.totalElements").isEqualTo(2);
		list.extractingPath("$.content[0].checkoutUrl").isEqualTo("https://checkout.example.com/" + second);
		assertThat(get(otherToken, "/api/orders")).bodyJson().extractingPath("$.totalElements").isEqualTo(0);
		assertProblem(get(otherToken, "/api/orders/" + first), 404, "Recurso não encontrado");
		assertProblem(get(token, "/api/orders/999999"), 404, "Recurso não encontrado");
		assertProblem(mvc.post().uri("/api/orders").exchange(), 401, "Não autenticado");
		assertProblem(mvc.get().uri("/api/orders/" + first).exchange(), 401, "Não autenticado");
	}

	// Webhook

	@Test
	void marksAsPaidOnceWhenTheEventIsRepeated() throws Exception {
		var id = id(order(token, null, product, 1));
		var event = completed("evt_" + id, id, "cs_" + id, 10010, "brl", "paid");

		var results = simultaneously(List.of(() -> webhook(event), () -> webhook(event)));

		assertThat(statuses(results)).containsOnly(204);
		assertThat(webhook(event)).hasStatus(204);
		var json = assertThat(get(token, "/api/orders/" + id)).bodyJson();
		json.extractingPath("$.status").isEqualTo("PAID");
		json.extractingPath("$.paidAt").isNotNull();
		json.extractingPath("$.checkoutUrl").isNull();
		json.extractingPath("$.paymentIssue").isNull();
		assertThat(count("payment_events WHERE event_id = 'evt_" + id + "'")).isEqualTo(1);
		assertThat(stockOf(product)).isEqualTo(4);
	}

	@Test
	void rejectsInvalidSignatures() throws Exception {
		var id = id(order(token, null, product, 1));
		var event = completed("evt_" + id, id, "cs_" + id, 10010, "brl", "paid");
		var signature = sign(event, WEBHOOK_SECRET);

		assertProblem(webhook(event, sign(event, "outro-segredo")), 400, "Assinatura inválida");
		assertProblem(webhook(event.replace("10010", "10011"), signature), 400, "Assinatura inválida");
		assertProblem(webhook(event, "lixo"), 400, "Assinatura inválida");
		assertProblem(mvc.post()
			.uri("/api/webhooks/stripe")
			.contentType(MediaType.APPLICATION_JSON)
			.content(event)
			.exchange(), 400, "Assinatura inválida");
		assertStatus(id, "PENDING", null);
	}

	@ParameterizedTest
	@CsvSource({ "10009, brl, ''", "10010, usd, ''", "10010, brl, cs_outra" })
	void doesNotAcceptDivergentPayment(long amount, String currency, String otherSession) {
		var id = id(order(token, null, product, 1));
		var session = otherSession.isEmpty() ? "cs_" + id : otherSession;

		assertThat(webhook(completed("evt_" + id, id, session, amount, currency, "paid"))).hasStatus(204);

		assertStatus(id, "PENDING", "PAYMENT_MISMATCH");
		assertThat(get(token, "/api/orders/" + id)).bodyJson().extractingPath("$.checkoutUrl").isNull();
	}

	@Test
	void ignoresUnpaidUnknownAndUnrelatedEvents() {
		var id = id(order(token, null, product, 1));

		assertThat(webhook(completed("evt_a" + id, id, "cs_" + id, 10010, "brl", "unpaid"))).hasStatus(204);
		assertThat(webhook(completed("evt_b" + id, 999_999, "cs_x", 10010, "brl", "paid"))).hasStatus(204);
		assertThat(webhook(completed("evt_c" + id, id, "cs_" + id, 10010, "brl", "paid")
			.replace("checkout.session.completed", "checkout.session.async_payment_failed"))).hasStatus(204);

		assertStatus(id, "PENDING", null);
		assertThat(count("payment_events WHERE event_id = 'evt_b" + id + "'")).isEqualTo(1);
	}

	@Test
	void restoresStockOnceWhenTheSessionExpires() {
		var id = id(order(token, null, product, 2));

		assertThat(webhook(expired("evt_a" + id, id))).hasStatus(204);
		assertThat(webhook(expired("evt_b" + id, id))).hasStatus(204);

		assertStatus(id, "CANCELED", null);
		assertThat(stockOf(product)).isEqualTo(5);
	}

	@Test
	void recordsPaymentReceivedAfterCancellation() {
		var id = id(order(token, null, product, 1));
		webhook(expired("evt_a" + id, id));

		assertThat(webhook(completed("evt_b" + id, id, "cs_" + id, 10010, "brl", "paid"))).hasStatus(204);

		assertStatus(id, "CANCELED", "PAID_AFTER_CANCELLATION");
		assertThat(stockOf(product)).isEqualTo(5);
		assertThat(jdbc.queryForObject("SELECT payment_intent_id FROM payment_events WHERE event_id = ?", String.class,
				"evt_b" + id))
			.isEqualTo("pi_teste");
	}

	@Test
	void ignoresExpirationAfterPayment() {
		var id = id(order(token, null, product, 1));
		webhook(completed("evt_a" + id, id, "cs_" + id, 10010, "brl", "paid"));

		assertThat(webhook(expired("evt_b" + id, id))).hasStatus(204);

		assertStatus(id, "PAID", null);
		assertThat(stockOf(product)).isEqualTo(4);
	}

	@Test
	void processesEventAgainWhenTheFirstAttemptFailed() {
		var id = id(order(token, null, product, 1));
		// Devolver uma unidade passa do limite da coluna, então o banco recusa a transação.
		jdbc.update("UPDATE products SET stock = ? WHERE id = ?", Integer.MAX_VALUE, product);

		assertThat(webhook(expired("evt_" + id, id))).hasStatus(500);
		assertStatus(id, "PENDING", null);
		jdbc.update("UPDATE products SET stock = 4 WHERE id = ?", product);
		assertThat(webhook(expired("evt_" + id, id))).hasStatus(204);

		assertStatus(id, "CANCELED", null);
		assertThat(stockOf(product)).isEqualTo(5);
	}

	// Recuperação

	@Test
	void releasesStockOfOrderAbandonedBeforeTheCheckout() {
		var abandoned = id(order(token, "chave", product, 1));
		var recent = id(order(token, null, product, 1));
		jdbc.update("UPDATE orders SET checkout_session_id = NULL, checkout_url = NULL WHERE id IN (?, ?)", abandoned,
				recent);
		jdbc.update("UPDATE orders SET created_at = created_at - interval '4 minutes' WHERE id = ?", abandoned);
		assertProblem(order(token, "chave", product, 1), 409, "Pedido em processamento");

		recovery.recover();
		recovery.recover();

		assertStatus(abandoned, "CANCELED", null);
		assertStatus(recent, "PENDING", null);
		assertThat(stockOf(product)).isEqualTo(4);
		assertThat(order(token, "chave", product, 1)).hasStatus(201);
	}

	@Test
	void reconcilesOverdueOrdersWithoutMarkingThemAsPaid() {
		var expired = id(order(token, null, product, 1));
		var complete = id(order(token, null, product, 1));
		jdbc.update("UPDATE orders SET checkout_expires_at = now() - interval '6 minutes' WHERE id IN (?, ?)", expired,
				complete);
		given(gateway.status("cs_" + expired)).willReturn(SessionStatus.EXPIRED);
		given(gateway.status("cs_" + complete)).willReturn(SessionStatus.COMPLETE);
		assertThat(get(token, "/api/orders/" + expired)).bodyJson().extractingPath("$.checkoutUrl").isNull();

		recovery.recover();

		assertStatus(expired, "CANCELED", null);
		assertStatus(complete, "PENDING", null);
		assertThat(stockOf(product)).isEqualTo(4);
		// Limpa o pedido pendente para não interferir nos outros testes.
		orders.expireCheckout(complete, "cs_" + complete);
	}

	@Test
	void documentsOrders() {
		var json = assertThat(mvc.get().uri("/v3/api-docs")).hasStatusOk().bodyJson();
		json.extractingPath("$.paths['/api/orders'].post.security[0].bearerAuth").isNotNull();
		json.extractingPath("$.paths['/api/orders'].post.parameters[*].name").asArray().containsExactly("Idempotency-Key");
		json.extractingPath("$.paths['/api/webhooks/stripe'].post").isNotNull();
	}

	private long newProduct(String price, int units) {
		return jdbc.queryForObject("""
				INSERT INTO products (title, description, price, cover, stock)
				VALUES ('Produto', 'Descrição', ?, 'https://example.com/a.jpg', ?) RETURNING id""", Long.class,
				new BigDecimal(price), units);
	}

	private String newUserToken() {
		var id = jdbc.queryForObject("""
				INSERT INTO users (name, email, password_hash, created_at) VALUES ('Ana', ?, 'x', now())
				RETURNING id""", Long.class, UUID.randomUUID() + "@example.com");
		var now = Instant.now();
		var claims = JwtClaimsSet.builder()
			.issuer("luizshop-api")
			.subject(id.toString())
			.issuedAt(now)
			.expiresAt(now.plusSeconds(900))
			.build();
		return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
			.getTokenValue();
	}

	private static String userId(String token) {
		var payload = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
		return JsonPath.read(payload, "$.sub");
	}

	private MvcTestResult order(String token, String key, long productId, int quantity) {
		return post(token, key, """
				{"items": [{"productId": %d, "quantity": %d}]}""".formatted(productId, quantity));
	}

	private MvcTestResult post(String token, String key, String body) {
		var request = mvc.post()
			.uri("/api/orders")
			.header("Authorization", "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON)
			.content(body);
		if (key != null) {
			request.header("Idempotency-Key", key);
		}
		return request.exchange();
	}

	private MvcTestResult get(String token, String uri) {
		return mvc.get().uri(uri).header("Authorization", "Bearer " + token).exchange();
	}

	private static String completed(String eventId, long orderId, String sessionId, long amount, String currency,
			String paymentStatus) {
		return event(eventId, "checkout.session.completed", """
				"id": "%s", "client_reference_id": "%d", "amount_total": %d, "currency": "%s", "payment_status": "%s",
				"payment_intent": "pi_teste", "status": "complete\"""".formatted(sessionId, orderId, amount, currency,
				paymentStatus));
	}

	private static String expired(String eventId, long orderId) {
		return event(eventId, "checkout.session.expired", """
				"id": "cs_%d", "client_reference_id": "%d", "amount_total": 10010, "currency": "brl",
				"payment_status": "unpaid", "status": "expired\"""".formatted(orderId, orderId));
	}

	// Versão antiga de propósito: a conta do Stripe pode enviar uma versão diferente da do SDK.
	private static String event(String id, String type, String session) {
		return """
				{"id": "%s", "object": "event", "api_version": "2024-06-20", "type": "%s", "livemode": false,
				 "data": {"object": {"object": "checkout.session", %s}}}""".formatted(id, type, session);
	}

	private MvcTestResult webhook(String event) {
		return webhook(event, sign(event, WEBHOOK_SECRET));
	}

	private MvcTestResult webhook(String event, String signature) {
		return mvc.post()
			.uri("/api/webhooks/stripe")
			.contentType(MediaType.APPLICATION_JSON)
			.header("Stripe-Signature", signature)
			.content(event)
			.exchange();
	}

	private static String sign(String payload, String secret) {
		try {
			var timestamp = Instant.now().getEpochSecond();
			return "t=" + timestamp + ",v1=" + Webhook.Util.computeHmacSha256(secret, timestamp + "." + payload);
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	private int stockOf(long productId) {
		return jdbc.queryForObject("SELECT stock FROM products WHERE id = ?", Integer.class, productId);
	}

	private int count(String fromWhere) {
		return jdbc.queryForObject("SELECT count(*) FROM " + fromWhere, Integer.class);
	}

	private void assertStatus(long id, String status, String issue) {
		var row = jdbc.queryForMap("SELECT status, payment_issue FROM orders WHERE id = ?", id);
		assertThat(row.get("status")).isEqualTo(status);
		assertThat(row.get("payment_issue")).isEqualTo(issue);
	}

	private static void assertProblem(MvcTestResult result, int status, String title) {
		var json = assertThat(result).hasStatus(status)
			.hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
			.bodyJson();
		json.extractingPath("$.title").isEqualTo(title);
	}

	private static String body(MvcTestResult result) {
		return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
	}

	private static long id(MvcTestResult result) {
		assertThat(result).hasStatus(201);
		return JsonPath.<Integer>read(body(result), "$.id");
	}

	private static List<Integer> statuses(List<MvcTestResult> results) {
		return results.stream().map(result -> result.getResponse().getStatus()).toList();
	}

	private static List<MvcTestResult> simultaneously(List<Callable<MvcTestResult>> calls) throws Exception {
		var barrier = new CyclicBarrier(calls.size());
		try (var executor = Executors.newFixedThreadPool(calls.size())) {
			var futures = new ArrayList<Future<MvcTestResult>>();
			for (var call : calls) {
				futures.add(executor.submit(() -> {
					barrier.await();
					return call.call();
				}));
			}
			var results = new ArrayList<MvcTestResult>();
			for (var future : futures) {
				results.add(future.get());
			}
			return results;
		}
	}

}
