package com.luizshop.api.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.stereotype.Component;

/**
 * Descobre o IP do visitante, usado nos limites de tentativas. O X-Forwarded-For pode ser forjado por quem
 * chama a API diretamente, então só vale quando a requisição traz o segredo que o site acrescenta.
 */
@Component
class ClientIpResolver {

	static final String SECRET_HEADER = "X-Origin-Secret";

	private final byte[] secret;

	ClientIpResolver(AuthProperties properties) {
		var value = properties.originSecret();
		this.secret = (value == null ? "" : value.strip()).getBytes(StandardCharsets.UTF_8);
	}

	String resolve(HttpServletRequest request) {
		var forwardedFor = request.getHeader("X-Forwarded-For");
		if (forwardedFor == null || !comesFromSite(request)) {
			return request.getRemoteAddr();
		}
		// O site grava o IP do visitante na primeira posição; os proxies seguintes acrescentam os deles.
		var visitor = forwardedFor.split(",", 2)[0].strip();
		return visitor.isEmpty() ? request.getRemoteAddr() : visitor;
	}

	private boolean comesFromSite(HttpServletRequest request) {
		var received = request.getHeader(SECRET_HEADER);
		return secret.length > 0 && received != null
				&& MessageDigest.isEqual(secret, received.getBytes(StandardCharsets.UTF_8));
	}

}
