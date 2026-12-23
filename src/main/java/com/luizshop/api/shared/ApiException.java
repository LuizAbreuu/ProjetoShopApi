package com.luizshop.api.shared;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * Erro esperado da API, respondido como Problem Details.
 */
public class ApiException extends ErrorResponseException {

	public ApiException(HttpStatus status, String title, String detail) {
		super(status, problem(status, title, detail), null);
	}

	/**
	 * Acrescenta um campo ao corpo da resposta.
	 */
	public ApiException with(String name, Object value) {
		getBody().setProperty(name, value);
		return this;
	}

	static ProblemDetail problem(HttpStatus status, String title, String detail) {
		var problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setTitle(title);
		return problem;
	}

}
