package com.luizshop.api.auth;

import java.util.Locale;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record LoginRequest(
		@NotNull(message = "é obrigatório") @Size(max = 254, message = "deve ter no máximo 254 caracteres") @Pattern(
				regexp = EMAIL, message = "deve ser um e-mail válido") String email,
		@NotNull(message = "é obrigatória") @MaxUtf8Bytes(MAX_PASSWORD_BYTES) String password) {

	static final int MAX_PASSWORD_BYTES = 72;

	static final String EMAIL = "[\\x21-\\x7E&&[^@]]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+";

	public LoginRequest {
		email = normalizeEmail(email);
	}

	static String normalizeEmail(String email) {
		return email == null ? null : email.strip().toLowerCase(Locale.ROOT);
	}

	@Override
	public String toString() {
		return "LoginRequest[]";
	}

}
