package com.luizshop.api.auth;

import java.time.Clock;
import java.time.Duration;

import com.luizshop.api.auth.AuthService.Session;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Autenticação", description = "Cadastro, login e renovação da sessão")
class AuthController {

	static final String REFRESH_COOKIE = "refresh_token";

	private static final String REFRESH_COOKIE_PATH = "/api/auth";

	private final AuthService service;

	private final AuthProperties properties;

	private final ClientIpResolver clientIp;

	private final Clock clock;

	AuthController(AuthService service, AuthProperties properties, ClientIpResolver clientIp,
			Clock clock) {
		this.service = service;
		this.properties = properties;
		this.clientIp = clientIp;
		this.clock = clock;
	}

	@PostMapping(path = "/register", produces = MediaType.APPLICATION_JSON_VALUE)
	@Operation(summary = "Cria a conta e já inicia a sessão",
			description = "Devolve o access token no corpo e o refresh token no cookie HttpOnly refresh_token.")
	@ApiResponse(responseCode = "201", description = "Conta criada")
	@ApiResponse(responseCode = "400", description = "Dados inválidos",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "E-mail já cadastrado",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "429", description = "Muitas tentativas; veja o cabeçalho Retry-After",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request, HttpServletRequest http) {
		return respond(HttpStatus.CREATED, service.register(request, clientIp.resolve(http)));
	}

	@PostMapping(path = "/login", produces = MediaType.APPLICATION_JSON_VALUE)
	@Operation(summary = "Inicia a sessão",
			description = "Devolve o access token no corpo e o refresh token no cookie HttpOnly refresh_token.")
	@ApiResponse(responseCode = "200", description = "Sessão iniciada")
	@ApiResponse(responseCode = "400", description = "Dados inválidos",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "401", description = "E-mail ou senha inválidos",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "429", description = "Muitas tentativas; veja o cabeçalho Retry-After",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
		return respond(HttpStatus.OK, service.login(request, clientIp.resolve(http)));
	}

	@PostMapping(path = "/refresh", produces = MediaType.APPLICATION_JSON_VALUE)
	@Operation(summary = "Troca o refresh token do cookie por um novo e emite outro access token",
			description = "Reutilizar um token já trocado encerra a sessão.")
	@ApiResponse(responseCode = "200", description = "Sessão renovada")
	@ApiResponse(responseCode = "401", description = "Sessão ausente, expirada ou revogada",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "Outra chamada acabou de renovar a sessão; tente novamente",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	ResponseEntity<AuthResponse> refresh(
			@CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken) {
		try {
			return respond(HttpStatus.OK, service.refresh(refreshToken));
		}
		catch (InvalidSessionException ex) {
			ex.getHeaders().add(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO));
			throw ex;
		}
	}

	@PostMapping("/logout")
	@Operation(summary = "Encerra a sessão e apaga o cookie",
			description = "O access token já emitido continua válido até expirar; o cliente deve descartá-lo.")
	@ApiResponse(responseCode = "204", description = "Sessão encerrada, ou não havia sessão")
	ResponseEntity<Void> logout(@CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken) {
		service.logout(refreshToken);
		return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO)).build();
	}

	private ResponseEntity<AuthResponse> respond(HttpStatus status, Session session) {
		var token = session.refreshToken();
		var maxAge = Duration.between(clock.instant(), token.expiresAt());
		return ResponseEntity.status(status)
			.header(HttpHeaders.SET_COOKIE, cookie(token.value(), maxAge))
			.body(session.response());
	}

	private String cookie(String value, Duration maxAge) {
		return ResponseCookie.from(REFRESH_COOKIE, value)
			.httpOnly(true)
			.secure(properties.refreshCookieSecure())
			.sameSite("Strict")
			.path(REFRESH_COOKIE_PATH)
			.maxAge(maxAge)
			.build()
			.toString();
	}

}
