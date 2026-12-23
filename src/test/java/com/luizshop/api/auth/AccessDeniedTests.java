package com.luizshop.api.auth;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Ainda não há papéis de usuário, então o 403 é provocado por uma regra que existe só neste teste.
 */
@WebMvcTest(MeController.class)
@Import({ SecurityErrorHandler.class, AccessDeniedTests.DenyAllConfig.class })
class AccessDeniedTests {

	@Autowired
	private MockMvcTester mvc;

	@MockitoBean
	private AuthService service;

	@Test
	@WithMockUser
	void returnsProblem() {
		var response = assertThat(mvc.get().uri("/api/me")).hasStatus(403)
			.hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
			.bodyJson();
		response.extractingPath("$.title").isEqualTo("Acesso negado");
		response.extractingPath("$.status").isEqualTo(403);
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class DenyAllConfig {

		@Bean
		SecurityFilterChain denyAll(HttpSecurity http, SecurityErrorHandler errors) throws Exception {
			return http.authorizeHttpRequests(requests -> requests.anyRequest().denyAll())
				.exceptionHandling(handling -> handling.accessDeniedHandler(errors))
				.build();
		}

	}

}
