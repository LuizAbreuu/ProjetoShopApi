package com.luizshop.api.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import com.luizshop.api.shared.ApiException;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Limita as tentativas de login, por IP com e-mail e por IP, e os cadastros por IP, em janelas fixas. Fica em
 * memória, então vale para uma única instância da aplicação.
 */
@Component
class AttemptLimiter {

	static final int MAX_PER_EMAIL = 5;

	static final int MAX_PER_IP = 30;

	static final int MAX_REGISTRATIONS_PER_IP = 10;

	static final int MAX_ENTRIES = 10_000;

	static final Duration WINDOW = Duration.ofMinutes(15);

	private static final class Attempts {

		private final Instant resetsAt;

		private int count;

		private Attempts(Instant resetsAt) {
			this.resetsAt = resetsAt;
		}

	}

	// A ordem de inserção é também a ordem de expiração, porque a janela tem duração fixa.
	private final Map<String, Attempts> entries = new LinkedHashMap<>();

	private final Clock clock;

	AttemptLimiter(Clock clock) {
		this.clock = clock;
	}

	/**
	 * Conta a tentativa antes de verificar a senha, para que chamadas em paralelo não passem do limite.
	 */
	synchronized void acquire(String ip, String email) {
		var now = clock.instant();
		removeExpired(now);
		rejectIfExhausted(ip, MAX_PER_IP, now);
		rejectIfExhausted(emailKey(ip, email), MAX_PER_EMAIL, now);
		increment(ip, now);
		increment(emailKey(ip, email), now);
	}

	/**
	 * Conta também os cadastros recusados: a resposta revela se o e-mail já tem conta.
	 */
	synchronized void acquireRegistration(String ip) {
		var now = clock.instant();
		var key = "cadastro " + ip;
		removeExpired(now);
		rejectIfExhausted(key, MAX_REGISTRATIONS_PER_IP, now);
		increment(key, now);
	}

	/**
	 * Um login correto zera o contador do e-mail e devolve a tentativa contada para o IP.
	 */
	synchronized void succeeded(String ip, String email) {
		entries.remove(emailKey(ip, email));
		var attempts = entries.get(ip);
		if (attempts != null && --attempts.count <= 0) {
			entries.remove(ip);
		}
	}

	synchronized int size() {
		return entries.size();
	}

	synchronized void clear() {
		entries.clear();
	}

	private void removeExpired(Instant now) {
		var iterator = entries.values().iterator();
		while (iterator.hasNext() && !now.isBefore(iterator.next().resetsAt)) {
			iterator.remove();
		}
	}

	private void rejectIfExhausted(String key, int max, Instant now) {
		var attempts = entries.get(key);
		if (attempts != null && attempts.count >= max) {
			var seconds = Duration.between(now, attempts.resetsAt).plusMillis(999).toSeconds();
			var exception = new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Muitas tentativas",
					"Muitas tentativas. Aguarde antes de tentar novamente.");
			exception.getHeaders().set(HttpHeaders.RETRY_AFTER, String.valueOf(Math.max(1, seconds)));
			throw exception;
		}
	}

	private void increment(String key, Instant now) {
		var attempts = entries.get(key);
		if (attempts == null) {
			if (entries.size() >= MAX_ENTRIES) {
				entries.remove(entries.keySet().iterator().next());
			}
			attempts = new Attempts(now.plus(WINDOW));
			entries.put(key, attempts);
		}
		attempts.count++;
	}

	private static String emailKey(String ip, String email) {
		return ip + " " + email;
	}

}
