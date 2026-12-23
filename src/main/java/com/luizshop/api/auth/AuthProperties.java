package com.luizshop.api.auth;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("auth")
record AuthProperties(String jwtSecret, Duration accessTokenTtl, Duration refreshTokenTtl,
		Duration refreshConcurrencyWindow, boolean refreshCookieSecure, String originSecret) {
}
