package com.luizshop.api.auth;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.jayway.jsonpath.JsonPath;
import com.luizshop.api.TestcontainersConfiguration;
import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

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
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AuthApiIT {

	private static final String PASSWORD = "senha-correta";

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JwtEncoder jwtEncoder;

	@Autowired
	private AttemptLimiter limiter;

	private final String email = UUID.randomUUID() + "@example.com";

	@BeforeEach
	void resetLimiter() {
		limiter.clear();
	}

	@Test
	void registersAndStartsSession() {
		var result = register(" Ana Souza ", email.toUpperCase());

		var json = assertThat(result).hasStatus(201).bodyJson();
		json.extractingPath("$.tokenType").isEqualTo("Bearer");
		json.extractingPath("$.expiresIn").isEqualTo(900);
		json.extractingPath("$.user.name").isEqualTo("Ana Souza");
		json.extractingPath("$.user.email").isEqualTo(email);
		assertThat(body(result)).doesNotContain("password", refreshCookie(result).getValue());
		assertThat(result.getResponse().getHeader("Set-Cookie")).startsWith("refresh_token=")
			.contains("Path=/api/auth;", "Max-Age=", "; Secure", "; HttpOnly", "; SameSite=Strict");
		assertThat(result.getResponse().getHeader("Cache-Control")).contains("no-store");

		var me = assertThat(me(accessToken(result))).hasStatusOk().bodyJson();
		me.extractingPath("$.email").isEqualTo(email);
		me.extractingPath("$.name").isEqualTo("Ana Souza");
	}

	@Test
	void storesOnlyHashes() {
		var cookie = refreshCookie(register("Ana", email)).getValue();

		assertThat(jdbc.queryForObject("SELECT password_hash FROM users WHERE email = ?", String.class, email))
			.startsWith("$2a$10$");
		var secret = RefreshToken.parse(cookie).orElseThrow().secret();
		assertThat(jdbc.queryForObject("SELECT token_hash FROM refresh_sessions WHERE id = ?", byte[].class,
				sessionId(cookie)))
			.isEqualTo(RefreshToken.hash(secret))
			.isNotEqualTo(secret);
	}

	@Test
	void rejectsDuplicateEmailIgnoringCase() {
		register("Ana", email);

		assertProblem(register("Outra", email.toUpperCase()), 409, "E-mail já cadastrado");
	}

	@Test
	void acceptsOnlyOneOfSimultaneousRegistrations() throws Exception {
		assertThat(statuses(simultaneously(4, () -> register("Ana", email)))).containsExactlyInAnyOrder(201, 409, 409,
				409);
	}

	@ParameterizedTest
	@CsvSource({ "'', a@example.com, senha-correta, name", "Ana, invalido, senha-correta, email",
			"Ana, a@example.com, curta, password",
			// 37 caracteres, mas 74 bytes em UTF-8
			"Ana, a@example.com, ééééééééééééééééééééééééééééééééééééé, password" })
	void validatesRegistration(String name, String address, String password, String field) {
		var result = post("/api/auth/register", credentials(name, address, password));

		assertProblem(result, 400, "Parâmetros inválidos");
		assertThat(result).bodyJson().extractingPath("$.errors[*].name").asArray().containsExactly(field);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "{", "[]" })
	void rejectsMalformedBody(String body) {
		assertProblem(post("/api/auth/login", body), 400, "Requisição inválida");
	}

	@Test
	void logsInIgnoringEmailCase() {
		register("Ana", email);

		var result = login(email.toUpperCase(), PASSWORD);

		assertThat(result).hasStatusOk();
		assertThat(me(accessToken(result))).hasStatusOk();
	}

	@Test
	void usesTheSameErrorForWrongPasswordAndUnknownEmail() {
		register("Ana", email);

		var wrongPassword = login(email, "senha-errada");
		var unknownEmail = login("ninguem-" + email, "senha-errada");

		assertProblem(wrongPassword, 401, "Credenciais inválidas");
		assertThat(unknownEmail).hasStatus(401);
		assertThat(body(unknownEmail)).isEqualTo(body(wrongPassword));
		assertThat(wrongPassword.getResponse().getCookies()).isEmpty();
	}

	@Test
	void limitsLoginAttempts() {
		register("Ana", email);
		for (int i = 0; i < AttemptLimiter.MAX_PER_EMAIL; i++) {
			assertThat(login(email, "senha-errada")).hasStatus(401);
		}

		var blocked = login(email, PASSWORD);

		assertProblem(blocked, 429, "Muitas tentativas");
		assertThat(Integer.parseInt(blocked.getResponse().getHeader("Retry-After"))).isBetween(1, 900);
	}

	@Test
	void limitsRegistrations() {
		for (int i = 0; i < AttemptLimiter.MAX_REGISTRATIONS_PER_IP; i++) {
			assertThat(register("Ana", i + email)).hasStatus(201);
		}

		assertProblem(register("Ana", email), 429, "Muitas tentativas");
	}

	@Test
	void exposesHealthWithoutDetails() {
		for (var uri : List.of("/actuator/health", "/actuator/health/liveness")) {
			assertThat(mvc.get().uri(uri)).hasStatusOk().bodyJson().doesNotHavePath("$.components");
		}
	}

	@Test
	void requiresAuthenticationOutsidePublicRoutes() {
		var result = mvc.get().uri("/api/me").exchange();

		assertProblem(result, 401, "Não autenticado");
		assertThat(result.getResponse().getHeader("WWW-Authenticate")).startsWith("Bearer");
		assertProblem(mvc.get().uri("/api/orders").exchange(), 401, "Não autenticado");
		assertProblem(mvc.post().uri("/api/products").exchange(), 401, "Não autenticado");
		assertThat(mvc.get().uri("/swagger-ui/index.html")).hasStatusOk();
	}

	@Test
	void rejectsExpiredTamperedAndForeignTokens() {
		var registered = register("Ana", email);
		var userId = JsonPath.<Integer>read(body(registered), "$.user.id").toString();
		var now = Instant.now();
		var expired = token(userId, JwtConfig.ISSUER, now.minusSeconds(901), now.minusSeconds(1));
		var foreign = token(userId, "outra-api", now, now.plusSeconds(60));
		var parts = accessToken(registered).split("\\.");
		var otherPayload = token("999999", JwtConfig.ISSUER, now, now.plusSeconds(60)).split("\\.")[1];
		var tampered = parts[0] + "." + otherPayload + "." + parts[2];
		var unsigned = "eyJhbGciOiJub25lIn0." + parts[1] + ".";

		for (var invalid : List.of(expired, foreign, tampered, unsigned, "lixo")) {
			assertProblem(me(invalid), 401, "Não autenticado");
		}
	}

	@Test
	void rejectsTokenOfDeletedUser() {
		var token = accessToken(register("Ana", email));
		jdbc.update("DELETE FROM users WHERE email = ?", email);

		assertProblem(me(token), 401, "Sessão inválida");
	}

	@Test
	void rotatesRefreshToken() {
		var first = refreshCookie(register("Ana", email));

		// Um access token vencido no cabeçalho não pode impedir a renovação.
		var result = mvc.post()
			.uri("/api/auth/refresh")
			.cookie(first)
			.header("Authorization", "Bearer vencido")
			.exchange();

		assertThat(result).hasStatusOk();
		assertThat(refreshCookie(result).getValue()).isNotEqualTo(first.getValue());
		assertThat(me(accessToken(result))).hasStatusOk();
		assertThat(refresh(refreshCookie(result))).hasStatusOk();
	}

	@Test
	void revokesFamilyWhenReplacedTokenIsReused() {
		var first = refreshCookie(register("Ana", email));
		var otherDevice = refreshCookie(login(email, PASSWORD));
		var second = refreshCookie(refresh(first));
		jdbc.update("UPDATE refresh_sessions SET rotated_at = rotated_at - interval '11 seconds' WHERE id = ?",
				sessionId(first.getValue()));

		var reused = refresh(first);

		assertProblem(reused, 401, "Sessão inválida");
		assertThat(refreshCookie(reused).getMaxAge()).isZero();
		assertThat(refresh(second)).hasStatus(401);
		assertThat(refresh(otherDevice)).hasStatusOk();
	}

	@Test
	void revokesFamilyImmediatelyWhenOlderTokenIsReused() {
		var first = refreshCookie(register("Ana", email));
		var third = refreshCookie(refresh(refreshCookie(refresh(first))));

		assertThat(refresh(first)).hasStatus(401);
		assertThat(refresh(third)).hasStatus(401);
	}

	@Test
	void issuesOnlyOneTokenForSimultaneousRefreshes() throws Exception {
		var cookie = refreshCookie(register("Ana", email));

		var results = simultaneously(4, () -> refresh(cookie));

		assertThat(statuses(results)).containsExactlyInAnyOrder(200, 409, 409, 409);
		var loser = results.stream().filter(result -> result.getResponse().getStatus() == 409).findFirst().orElseThrow();
		assertProblem(loser, 409, "Renovação em andamento");
		assertThat(loser.getResponse().getCookies()).isEmpty();
		var winner = results.stream().filter(result -> result.getResponse().getStatus() == 200).findFirst().orElseThrow();
		assertThat(refresh(refreshCookie(winner))).hasStatusOk();
	}

	@Test
	void rejectsExpiredMissingAndMalformedRefreshTokens() {
		var cookie = refreshCookie(register("Ana", email));
		jdbc.update("UPDATE refresh_sessions SET expires_at = ? WHERE id = ?",
				Timestamp.from(Instant.now().minusSeconds(1)), sessionId(cookie.getValue()));

		assertProblem(refresh(cookie), 401, "Sessão inválida");
		assertProblem(mvc.post().uri("/api/auth/refresh").exchange(), 401, "Sessão inválida");
		assertProblem(refresh(new Cookie("refresh_token", "lixo")), 401, "Sessão inválida");
	}

	@Test
	void logsOut() {
		var cookie = refreshCookie(register("Ana", email));

		var result = mvc.post().uri("/api/auth/logout").cookie(cookie).exchange();

		assertThat(result).hasStatus(204);
		assertThat(refreshCookie(result).getMaxAge()).isZero();
		assertThat(refreshCookie(result).getPath()).isEqualTo("/api/auth");
		assertThat(refresh(cookie)).hasStatus(401);
		assertThat(mvc.post().uri("/api/auth/logout")).hasStatus(204);
	}

	@Test
	void documentsAuthentication() {
		var json = assertThat(mvc.get().uri("/v3/api-docs")).hasStatusOk().bodyJson();
		json.extractingPath("$.components.securitySchemes.bearerAuth.scheme").isEqualTo("bearer");
		json.extractingPath("$.paths['/api/me'].get.security[0].bearerAuth").isNotNull();
		json.doesNotHavePath("$.paths['/api/me'].get.parameters");
		json.doesNotHavePath("$.paths['/api/products'].get.security");
	}

	private MvcTestResult register(String name, String address) {
		return post("/api/auth/register", credentials(name, address, PASSWORD));
	}

	private MvcTestResult login(String address, String password) {
		return post("/api/auth/login", """
				{"email": "%s", "password": "%s"}""".formatted(address, password));
	}

	private MvcTestResult refresh(Cookie cookie) {
		return mvc.post().uri("/api/auth/refresh").cookie(cookie).exchange();
	}

	private MvcTestResult me(String accessToken) {
		return mvc.get().uri("/api/me").header("Authorization", "Bearer " + accessToken).exchange();
	}

	private MvcTestResult post(String uri, String body) {
		return mvc.post().uri(uri).contentType(MediaType.APPLICATION_JSON).content(body).exchange();
	}

	private String token(String subject, String issuer, Instant issuedAt, Instant expiresAt) {
		var claims = JwtClaimsSet.builder()
			.issuer(issuer)
			.subject(subject)
			.issuedAt(issuedAt)
			.expiresAt(expiresAt)
			.build();
		return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
			.getTokenValue();
	}

	private static String credentials(String name, String address, String password) {
		return """
				{"name": "%s", "email": "%s", "password": "%s"}""".formatted(name, address, password);
	}

	private static String body(MvcTestResult result) {
		return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
	}

	private static String accessToken(MvcTestResult result) {
		return JsonPath.read(body(result), "$.accessToken");
	}

	private static Cookie refreshCookie(MvcTestResult result) {
		var cookie = result.getResponse().getCookie("refresh_token");
		assertThat(cookie).isNotNull();
		return cookie;
	}

	private static UUID sessionId(String cookie) {
		return RefreshToken.parse(cookie).orElseThrow().sessionId();
	}

	private static void assertProblem(MvcTestResult result, int status, String title) {
		var json = assertThat(result).hasStatus(status)
			.hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
			.bodyJson();
		json.extractingPath("$.status").isEqualTo(status);
		json.extractingPath("$.title").isEqualTo(title);
		json.extractingPath("$.detail").asString().isNotBlank();
	}

	private static List<Integer> statuses(List<MvcTestResult> results) {
		return results.stream().map(result -> result.getResponse().getStatus()).toList();
	}

	private static List<MvcTestResult> simultaneously(int calls, Callable<MvcTestResult> call) throws Exception {
		var barrier = new CyclicBarrier(calls);
		try (var executor = Executors.newFixedThreadPool(calls)) {
			var futures = new ArrayList<Future<MvcTestResult>>();
			for (int i = 0; i < calls; i++) {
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
