package com.luizshop.api.auth;

import com.luizshop.api.shared.OpenApiConfig;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Conta")
class MeController {

	private final AuthService service;

	MeController(AuthService service) {
		this.service = service;
	}

	@GetMapping(path = "/api/me", produces = MediaType.APPLICATION_JSON_VALUE)
	@Operation(summary = "Dados do usuário autenticado",
			security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH))
	@ApiResponse(responseCode = "200", description = "Usuário autenticado")
	@ApiResponse(responseCode = "401", description = "Access token ausente, expirado ou inválido",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	UserResponse me(@AuthenticationPrincipal Jwt jwt) {
		return service.findUser(Long.parseLong(jwt.getSubject()));
	}

}
