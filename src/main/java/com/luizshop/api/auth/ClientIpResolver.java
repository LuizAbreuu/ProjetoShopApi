package com.luizshop.api.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.stereotype.Component;

/**
 * Descobre o IP do visitante, usado nos limites de tentativas. O X-Forwarded-For pode ser forjado por quem
 * chama a API diretamente, então só vale quando a requisição traz o segredo que o site acrescenta.
 * <p>
 * Com o segredo configurado, quem chama a API sem passar pelo site divide um único limite: atrás dos proxies
 * da hospedagem, o IP da conexão muda a cada chamada e não identifica ninguém.
 */
@Component
class ClientIpResolver {

	static final String SECRET_HEADER = "X-Origin-Secret";

	static final String DIRECT_ACCESS = "acesso-direto";

	private final byte[] secret;

	ClientIpResolver(AuthProperties properties) {
		var value = properties.originSecret();
		this.secret = (value == null ? "" : value.strip()).getBytes(StandardCharsets.UTF_8);
	}

	String resolve(HttpServletRequest request) {
		if (secret.length == 0) {
			return request.getRemoteAddr();
		}
		if (!comesFromSite(request)) {
			return DIRECT_ACCESS;
		}
		var forwardedFor = request.getHeader("X-Forwarded-For");
		if (forwardedFor == null) {
			return request.getRemoteAddr();
		}
		// O site grava o IP do visitante na primeira posição; os proxies seguintes acrescentam os deles.
		var visitor = forwardedFor.split(",", 2)[0].strip();
		return visitor.isEmpty() ? request.getRemoteAddr() : visitor;
	}

	private boolean comesFromSite(HttpServletRequest request) {
		var received = request.getHeader(SECRET_HEADER);
		return received != null && MessageDigest.isEqual(secret, received.getBytes(StandardCharsets.UTF_8));
	}

}
