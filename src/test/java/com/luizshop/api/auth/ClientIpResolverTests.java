package com.luizshop.api.auth;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class ClientIpResolverTests {

	private final MockHttpServletRequest request = new MockHttpServletRequest();

	ClientIpResolverTests() {
		request.setRemoteAddr("10.0.0.1");
		request.addHeader("X-Forwarded-For", "203.0.113.7, 198.51.100.2");
	}

	@Test
	void usesTheVisitorSentByTheSite() {
		request.addHeader(ClientIpResolver.SECRET_HEADER, "segredo");

		assertThat(resolver("segredo").resolve(request)).isEqualTo("203.0.113.7");
	}

	@Test
	void sharesOneLimitAmongRequestsThatBypassTheSite() {
		assertThat(resolver("segredo").resolve(request)).isEqualTo(ClientIpResolver.DIRECT_ACCESS);

		request.addHeader(ClientIpResolver.SECRET_HEADER, "errado");
		request.setRemoteAddr("10.0.0.2");
		assertThat(resolver("segredo").resolve(request)).isEqualTo(ClientIpResolver.DIRECT_ACCESS);
	}

	@Test
	void ignoresForwardedAddressWhenNoSecretIsConfigured() {
		request.addHeader(ClientIpResolver.SECRET_HEADER, "");

		assertThat(resolver("").resolve(request)).isEqualTo("10.0.0.1");
		assertThat(resolver(null).resolve(request)).isEqualTo("10.0.0.1");
	}

	private static ClientIpResolver resolver(String secret) {
		return new ClientIpResolver(
				new AuthProperties("", Duration.ZERO, Duration.ZERO, Duration.ZERO, true, secret));
	}

}
