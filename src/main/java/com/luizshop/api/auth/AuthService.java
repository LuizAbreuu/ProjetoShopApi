package com.luizshop.api.auth;

import java.time.Clock;

import com.luizshop.api.auth.RefreshSessionService.IssuedToken;
import com.luizshop.api.shared.ApiException;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/**
 * Não abre transação nos métodos: o BCrypt é lento e não deve segurar uma conexão com o banco.
 */
@Service
class AuthService {

	record Session(AuthResponse response, IssuedToken refreshToken) {
	}

	private final UserRepository users;

	private final RefreshSessionService refreshSessions;

	private final AttemptLimiter limiter;

	private final PasswordEncoder passwordEncoder;

	private final JwtEncoder jwtEncoder;

	private final AuthProperties properties;

	private final Clock clock;

	// Comparado quando o e-mail não existe, para que a resposta leve o mesmo tempo.
	private final String unknownUserHash;

	AuthService(UserRepository users, RefreshSessionService refreshSessions, AttemptLimiter limiter,
			PasswordEncoder passwordEncoder, JwtEncoder jwtEncoder, AuthProperties properties, Clock clock) {
		this.users = users;
		this.refreshSessions = refreshSessions;
		this.limiter = limiter;
		this.passwordEncoder = passwordEncoder;
		this.jwtEncoder = jwtEncoder;
		this.properties = properties;
		this.clock = clock;
		this.unknownUserHash = passwordEncoder.encode("usuario-inexistente");
	}

	Session register(RegisterRequest request, String ip) {
		limiter.acquireRegistration(ip);
		if (users.findByEmail(request.email()).isPresent()) {
			throw emailTaken();
		}
		var user = new User(request.name(), request.email(), passwordEncoder.encode(request.password()),
				clock.instant());
		try {
			users.saveAndFlush(user);
		}
		catch (DataIntegrityViolationException ex) {
			// Outro cadastro com o mesmo e-mail terminou entre a consulta e a gravação.
			throw emailTaken();
		}
		return authenticated(refreshSessions.open(user));
	}

	Session login(LoginRequest request, String ip) {
		limiter.acquire(ip, request.email());
		var user = users.findByEmail(request.email());
		var hash = user.map(User::getPasswordHash).orElse(unknownUserHash);
		var matches = passwordEncoder.matches(request.password(), hash);
		if (user.isEmpty() || !matches) {
			throw new ApiException(HttpStatus.UNAUTHORIZED, "Credenciais inválidas", "E-mail ou senha inválidos.");
		}
		limiter.succeeded(ip, request.email());
		return authenticated(refreshSessions.open(user.get()));
	}

	Session refresh(String refreshToken) {
		return authenticated(refreshSessions.rotate(refreshToken));
	}

	void logout(String refreshToken) {
		refreshSessions.close(refreshToken);
	}

	UserResponse findUser(long id) {
		return users.findById(id).map(UserResponse::from).orElseThrow(InvalidSessionException::new);
	}

	private Session authenticated(IssuedToken refreshToken) {
		var now = clock.instant();
		var ttl = properties.accessTokenTtl();
		var claims = JwtClaimsSet.builder()
			.issuer(JwtConfig.ISSUER)
			.subject(refreshToken.user().id().toString())
			.issuedAt(now)
			.expiresAt(now.plus(ttl))
			.build();
		var header = JwsHeader.with(MacAlgorithm.HS256).build();
		var accessToken = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
		return new Session(new AuthResponse(accessToken, "Bearer", ttl.toSeconds(), refreshToken.user()),
				refreshToken);
	}

	private static ApiException emailTaken() {
		return new ApiException(HttpStatus.CONFLICT, "E-mail já cadastrado", "Já existe uma conta com este e-mail.");
	}

}
