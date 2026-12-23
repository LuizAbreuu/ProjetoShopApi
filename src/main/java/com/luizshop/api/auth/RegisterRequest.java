package com.luizshop.api.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
		@NotBlank(message = "é obrigatório") @Size(max = 100, message = "deve ter no máximo 100 caracteres") @Pattern(
				regexp = "[^\\p{Cntrl}\\p{Cs}]*", message = "contém caracteres inválidos") String name,
		@NotNull(message = "é obrigatório") @Size(max = 254, message = "deve ter no máximo 254 caracteres") @Pattern(
				regexp = LoginRequest.EMAIL, message = "deve ser um e-mail válido") String email,
		@NotNull(message = "é obrigatória") @Size(min = 8, message = "deve ter pelo menos 8 caracteres") @MaxUtf8Bytes(
				LoginRequest.MAX_PASSWORD_BYTES) String password) {

	public RegisterRequest {
		name = name == null ? null : name.strip();
		email = LoginRequest.normalizeEmail(email);
	}

	@Override
	public String toString() {
		return "RegisterRequest[]";
	}

}
