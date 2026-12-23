package com.luizshop.api.product;

import java.math.BigDecimal;
import java.util.List;

import com.luizshop.api.shared.PageResponse;
import com.luizshop.api.shared.ResourceNotFoundException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

@WebMvcTest(ProductController.class)
@AutoConfigureMockMvc(addFilters = false)
class ProductControllerTests {

	private static final ProductResponse PRODUCT = new ProductResponse(1L, "Teclado", "Teclado mecânico",
			new BigDecimal("199.90"), "https://example.com/teclado.jpg", 5);

	@Autowired
	private MockMvcTester mvc;

	@MockitoBean
	private ProductService service;

	@Test
	void usesDefaultPagination() {
		given(service.findAll(0, 12)).willReturn(new PageResponse<>(List.of(PRODUCT), 0, 12, 1, 1));

		assertThat(mvc.get().uri("/api/products")).hasStatusOk().bodyJson().isStrictlyEqualTo("""
				{
				  "content": [{
				    "id": 1,
				    "title": "Teclado",
				    "description": "Teclado mecânico",
				    "price": 199.90,
				    "cover": "https://example.com/teclado.jpg",
				    "stock": 5
				  }],
				  "page": 0,
				  "size": 12,
				  "totalElements": 1,
				  "totalPages": 1
				}
				""");
	}

	@ParameterizedTest
	@CsvSource({ "/api/products?page=-1, page", "/api/products?page=100001, page", "/api/products?page=abc, page",
			"/api/products?size=0, size", "/api/products?size=101, size", "/api/products/0, id",
			"/api/products/abc, id" })
	void rejectsInvalidParameters(String uri, String parameter) {
		var response = assertThat(mvc.get().uri(uri)).hasStatus(400)
			.hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
			.bodyJson();
		response.extractingPath("$.title").isEqualTo("Parâmetros inválidos");
		response.extractingPath("$.errors[0].name").isEqualTo(parameter);
		response.extractingPath("$.errors[0].message").asString().isNotBlank();
		verifyNoInteractions(service);
	}

	@Test
	void returnsProblemWhenProductDoesNotExist() {
		given(service.findById(99)).willThrow(new ResourceNotFoundException("Produto 99 não encontrado."));

		var response = assertThat(mvc.get().uri("/api/products/99")).hasStatus(404)
			.hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
			.bodyJson();
		response.extractingPath("$.status").isEqualTo(404);
		response.extractingPath("$.detail").isEqualTo("Produto 99 não encontrado.");
	}

	@Test
	void hidesDetailsOfUnexpectedErrors() {
		given(service.findById(1)).willThrow(new IllegalStateException("segredo"));

		assertThat(mvc.get().uri("/api/products/1")).hasStatus(500)
			.hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
			.bodyText()
			.doesNotContain("segredo");
	}

}
