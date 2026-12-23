# LuizShop API

API REST do e-commerce LuizShop. Nesta etapa ela oferece o catálogo de produtos.

**Stack:** Java 21, Spring Boot 4.2, Spring Data JPA, PostgreSQL 17, Flyway, springdoc (Swagger), JUnit e Testcontainers.

## Como rodar

Requisitos: JDK 21 e Docker em execução. O Maven vem pelo wrapper.

```bash
cp .env.example .env          # opcional: os valores padrão já servem para uso local
docker compose up -d --wait
./mvnw spring-boot:run        # no Windows: .\mvnw.cmd spring-boot:run
```

O banco usa a porta 5433 do computador, para não conflitar com um PostgreSQL já instalado na 5432. Para trocar, defina `POSTGRES_PORT` no `.env`.

O Flyway cria a tabela e cadastra os 6 produtos iniciais na primeira execução.

| Endereço | Conteúdo |
| --- | --- |
| http://localhost:8080/api/products | Catálogo |
| http://localhost:8080/swagger-ui.html | Swagger |
| http://localhost:8080/actuator/health | Saúde da aplicação |

Para parar o banco, use `docker compose down`. Com `-v`, os dados também são apagados.

## Endpoints

### `GET /api/products`

| Parâmetro | Padrão | Limites |
| --- | --- | --- |
| `page` | 0 (primeira página) | 0 a 100000 |
| `size` | 12 | 1 a 100 |

```json
{
  "content": [
    {
      "id": 3,
      "title": "Teclado Mecânico Gamer HyperX Alloy",
      "description": "...",
      "price": 199.99,
      "cover": "https://i.imgur.com/ldh1Q8O.jpg",
      "stock": 50
    }
  ],
  "page": 0,
  "size": 12,
  "totalElements": 6,
  "totalPages": 1
}
```

### `GET /api/products/{id}`

Retorna um produto no mesmo formato dos itens de `content`.

### Erros

Os erros seguem o padrão Problem Details (RFC 9457), com `Content-Type: application/problem+json`. Parâmetros inválidos retornam 400 com a lista `errors`; produto inexistente retorna 404.

```json
{
  "title": "Parâmetros inválidos",
  "status": 400,
  "detail": "Um ou mais parâmetros da requisição são inválidos.",
  "errors": [{ "name": "size", "message": "deve ser menor ou igual a 100" }]
}
```

## Testes

```bash
./mvnw test      # testes da camada web, sem Docker
./mvnw verify    # todos, incluindo integração com PostgreSQL real (requer Docker)
```

## Estrutura

```
src/main/java/com/luizshop/api
├── product   # catálogo: controller, service, repository, entidade e DTO
└── shared    # paginação, erros e configuração do OpenAPI
src/main/resources/db/migration   # migrations do Flyway
```
