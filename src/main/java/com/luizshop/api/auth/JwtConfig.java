package com.luizshop.api.auth;

import java.time.Duration;
import java.util.Base64;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AuthProperties.class)
class JwtConfig {

	static final String ISSUER = "luizshop-api";

	private static final int MIN_SECRET_BYTES = 32;

	@Bean
	JwtEncoder jwtEncoder(AuthProperties properties) {
		return NimbusJwtEncoder.withSecretKey(secretKey(properties)).algorithm(MacAlgorithm.HS256).build();
	}

	@Bean
	JwtDecoder jwtDecoder(AuthProperties properties) {
		var decoder = NimbusJwtDecoder.withSecretKey(secretKey(properties)).macAlgorithm(MacAlgorithm.HS256).build();
		// Quem emite e quem valida é a mesma aplicação, então não há diferença de relógio a tolerar.
		decoder.setJwtValidator(JwtValidators.createDefaultWithValidators(new JwtTimestampValidator(Duration.ZERO),
				new JwtIssuerValidator(ISSUER)));
		return decoder;
	}

	private static SecretKey secretKey(AuthProperties properties) {
		var secret = properties.jwtSecret();
		if (secret == null || secret.isBlank()) {
			throw new IllegalStateException("Defina a variável JWT_SECRET. Veja como gerar em .env.example.");
		}
		byte[] key;
		try {
			key = Base64.getDecoder().decode(secret.strip());
		}
		catch (IllegalArgumentException ex) {
			throw new IllegalStateException("JWT_SECRET não está em Base64. Veja como gerar em .env.example.");
		}
		if (key.length < MIN_SECRET_BYTES) {
			throw new IllegalStateException(
					"JWT_SECRET deve ter pelo menos %d bytes. Veja como gerar em .env.example.".formatted(MIN_SECRET_BYTES));
		}
		return new SecretKeySpec(key, "HmacSHA256");
	}

}
