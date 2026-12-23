package com.luizshop.api.product;

import java.math.BigDecimal;

import com.luizshop.api.TestcontainersConfiguration;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ProductApiIT {

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private ProductRepository products;

	@Test
	void listsSeededProducts() {
		var response = assertThat(mvc.get().uri("/api/products")).hasStatusOk().bodyJson();
		response.extractingPath("$.content[*].id").asArray().containsExactly(1, 2, 3, 4, 5, 6);
		response.extractingPath("$.totalElements").isEqualTo(6);
		response.extractingPath("$.totalPages").isEqualTo(1);
	}

	@Test
	void paginates() {
		var response = assertThat(mvc.get().uri("/api/products?page=1&size=4")).hasStatusOk().bodyJson();
		response.extractingPath("$.content[*].id").asArray().containsExactly(5, 6);
		response.extractingPath("$.page").isEqualTo(1);
		response.extractingPath("$.size").isEqualTo(4);
		response.extractingPath("$.totalPages").isEqualTo(2);
	}

	@Test
	void returnsEmptyPageBeyondTheEnd() {
		var response = assertThat(mvc.get().uri("/api/products?page=100000&size=100")).hasStatusOk().bodyJson();
		response.extractingPath("$.content").asArray().isEmpty();
		response.extractingPath("$.totalElements").isEqualTo(6);
	}

	@Test
	void findsProductById() {
		var response = assertThat(mvc.get().uri("/api/products/2")).hasStatusOk().bodyJson();
		response.extractingPath("$.title").isEqualTo("Notebook Gamer Lenovo Gaming 3i Intel Core i5-11300H");
		response.extractingPath("$.description").asString().startsWith("Lenovo ideapad Gaming 3i\nNovo").contains("15.6''");
		response.extractingPath("$.price").isEqualTo(3790.9);
		response.extractingPath("$.cover").isEqualTo("https://i.imgur.com/bM5IUKe.jpg");
		response.extractingPath("$.stock").isEqualTo(10);
	}

	@Test
	void returnsProblemWhenProductDoesNotExist() {
		assertThat(mvc.get().uri("/api/products/999")).hasStatus(404)
			.hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
			.bodyJson()
			.extractingPath("$.detail")
			.isEqualTo("Produto 999 não encontrado.");
	}

	@Test
	@Transactional
	void generatesIdsAfterTheSeed() {
		var saved = products.saveAndFlush(
				new Product("Mouse", "Mouse sem fio", new BigDecimal("89.90"), "https://example.com/mouse.jpg", 3));

		assertThat(saved.getId()).isGreaterThan(6);
	}

	@Test
	void exposesHealthAndApiDocs() {
		assertThat(mvc.get().uri("/actuator/health")).hasStatusOk();
		assertThat(mvc.get().uri("/v3/api-docs")).hasStatusOk()
			.bodyJson()
			.extractingPath("$.paths")
			.asMap()
			.containsKeys("/api/products", "/api/products/{id}");
	}

}
