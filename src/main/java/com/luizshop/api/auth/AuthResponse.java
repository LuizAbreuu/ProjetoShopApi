package com.luizshop.api.auth;

/**
 * @param expiresIn validade do access token, em segundos
 */
public record AuthResponse(String accessToken, String tokenType, long expiresIn, UserResponse user) {
}
