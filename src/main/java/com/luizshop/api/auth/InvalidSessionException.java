package com.luizshop.api.auth;

import com.luizshop.api.shared.ApiException;

import org.springframework.http.HttpStatus;

class InvalidSessionException extends ApiException {

	InvalidSessionException() {
		super(HttpStatus.UNAUTHORIZED, "Sessão inválida", "Sua sessão expirou ou foi encerrada. Faça login novamente.");
	}

}
