package com.luizshop.api.auth;

import java.time.Clock;
import java.time.Instant;

import com.luizshop.api.shared.ApiException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class RefreshSessionService {

	private static final Logger log = LoggerFactory.getLogger(RefreshSessionService.class);

	record IssuedToken(UserResponse user, String value, Instant expiresAt) {
	}

	private final RefreshSessionRepository sessions;

	private final AuthProperties properties;

	private final Clock clock;

	RefreshSessionService(RefreshSessionRepository sessions, AuthProperties properties, Clock clock) {
		this.sessions = sessions;
		this.properties = properties;
		this.clock = clock;
	}

	@Transactional
	public IssuedToken open(User user) {
		var now = clock.instant();
		sessions.deleteExpired(user, now);
		var secret = RefreshToken.newSecret();
		var session = sessions.save(new RefreshSession(user, RefreshToken.hash(secret), now,
				now.plus(properties.refreshTokenTtl())));
		return issue(session, secret);
	}

	/**
	 * Troca o token atual por um novo. O bloqueio da linha serializa as chamadas da mesma família: só uma
	 * das simultâneas recebe o token novo. A revogação precisa ser gravada mesmo com a resposta de erro.
	 */
	@Transactional(noRollbackFor = InvalidSessionException.class)
	public IssuedToken rotate(String cookie) {
		var token = RefreshToken.parse(cookie).orElseThrow(InvalidSessionException::new);
		var session = sessions.findByIdForUpdate(token.sessionId()).orElseThrow(InvalidSessionException::new);
		var now = clock.instant();
		var hash = RefreshToken.hash(token.secret());

		if (session.isExpired(now)) {
			sessions.delete(session);
			throw new InvalidSessionException();
		}
		if (session.wasReplacedWithin(properties.refreshConcurrencyWindow(), hash, now)) {
			throw new ApiException(HttpStatus.CONFLICT, "Renovação em andamento",
					"A sessão acabou de ser renovada por outra chamada. Tente novamente.");
		}
		if (!session.isCurrent(hash)) {
			log.warn("Refresh token reutilizado; sessão {} revogada", session.getId());
			sessions.delete(session);
			throw new InvalidSessionException();
		}

		var secret = RefreshToken.newSecret();
		session.rotate(RefreshToken.hash(secret), now);
		return issue(session, secret);
	}

	@Transactional
	public void close(String cookie) {
		RefreshToken.parse(cookie).ifPresent(token -> sessions.revoke(token.sessionId()));
	}

	private static IssuedToken issue(RefreshSession session, byte[] secret) {
		return new IssuedToken(UserResponse.from(session.getUser()), new RefreshToken(session.getId(), secret).value(),
				session.getExpiresAt());
	}

}
