# LuizShop API

[![CI](https://github.com/LuizAbreuu/ProjetoShopApi/actions/workflows/ci.yml/badge.svg)](https://github.com/LuizAbreuu/ProjetoShopApi/actions/workflows/ci.yml)

API REST do e-commerce LuizShop. Ela oferece catálogo de produtos, autenticação de usuários e pedidos com pagamento pelo Stripe em modo de teste.

**Stack:** Java 21, Spring Boot 4.2, Spring Security (JWT), Spring Data JPA, PostgreSQL 17, Flyway, Stripe Checkout, springdoc (Swagger), JUnit e Testcontainers.

**[Abrir a loja](https://projeto-shop.vercel.app)** · [Swagger da API publicada](https://luizshop-api.onrender.com/swagger-ui.html) · [Repositório do site](https://github.com/LuizAbreuu/ProjetoShop)

Para testar a compra, crie uma conta na loja e pague com o cartão de teste `4242 4242 4242 4242`, qualquer validade futura e qualquer CVC. A API usa um plano gratuito e dorme sem acessos, então a primeira resposta pode levar cerca de um minuto.

## Arquitetura

```mermaid
flowchart LR
    N[Navegador] --> V["Vercel<br>React"]
    V -- "/api/*" --> R["Render<br>Spring Boot"]
    R --> B[("Neon<br>PostgreSQL")]
    N -- pagamento --> S["Stripe<br>modo de teste"]
    S -- webhook assinado --> R
```

## Decisões técnicas

| Decisão | Motivo |
| --- | --- |
| Preço e total calculados no servidor | O cliente envia só produtos e quantidades, então não consegue alterar o valor cobrado. |
| Estoque reservado ao criar o pedido, com atualização condicional | Duas compras simultâneas da última unidade não vendem o mesmo item. O cancelamento devolve o estoque. |
| Só o webhook assinado marca o pedido como pago | A página de retorno do Stripe pode ser aberta por qualquer pessoa. |
| Eventos do Stripe registrados pelo ID | O Stripe pode enviar o mesmo aviso mais de uma vez, e a repetição não tem efeito. |
| Refresh token com rotação, guardado só como hash | Um token roubado e reutilizado encerra a sessão, e quem ler o banco não consegue usá-lo. |
| Pedido de outro usuário responde 404 | Não revela que o pedido existe. |
| Limites de tentativas por IP, com origem verificada | O cabeçalho com o IP pode ser forjado, então só vale quando vem do site. |
| Testes de integração com PostgreSQL real | Travas, restrições e migrations são testadas no mesmo banco usado em produção. |

## Como rodar

Requisitos: JDK 21 e Docker em execução. O Maven vem pelo wrapper.

```bash
cp .env.example .env          # depois preencha JWT_SECRET
docker compose up -d --wait
./mvnw spring-boot:run        # no Windows: .\mvnw.cmd spring-boot:run
```

O banco usa a porta 5433 do computador, para não conflitar com um PostgreSQL já instalado na 5432. Para trocar, defina `POSTGRES_PORT` no `.env`.

A aplicação não sobe sem `JWT_SECRET`. O `.env.example` mostra como gerar o valor.

O Flyway cria as tabelas e cadastra os 6 produtos iniciais na primeira execução.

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

### Autenticação

| Endpoint | Corpo | Sucesso | Erros |
| --- | --- | --- | --- |
| `POST /api/auth/register` | `name`, `email`, `password` | 201 com a sessão | 400, 409 (e-mail já cadastrado), 429 com `Retry-After` |
| `POST /api/auth/login` | `email`, `password` | 200 com a sessão | 400, 401, 429 com `Retry-After` |
| `POST /api/auth/refresh` | nenhum (usa o cookie) | 200 com a sessão | 401, 409 (renovação simultânea) |
| `POST /api/auth/logout` | nenhum (usa o cookie) | 204 | nenhum |
| `GET /api/me` | nenhum (usa `Authorization: Bearer`) | 200 com `id`, `name`, `email` | 401 |

O nome tem até 100 caracteres. A senha tem no mínimo 8 caracteres e no máximo 72 bytes, o limite do BCrypt.

```json
{
  "accessToken": "eyJ...",
  "tokenType": "Bearer",
  "expiresIn": 900,
  "user": { "id": 1, "name": "Ana Souza", "email": "ana@example.com" }
}
```

- **Access token:** JWT de 15 minutos, enviado em `Authorization: Bearer`. O cliente deve guardá-lo só em memória. Depois do logout ele continua válido até expirar.
- **Refresh token:** fica no cookie `refresh_token` (`HttpOnly`, `Secure`, `SameSite=Strict`, path `/api/auth`). O banco guarda só o hash. A sessão dura 30 dias a partir do login.
- **Rotação:** cada renovação troca o token. Usar um token já trocado encerra a sessão. A exceção são os 10 segundos após a troca: o token anterior recebe 409, sem token novo e sem encerrar a sessão, porque pode ser outra aba renovando ao mesmo tempo. O cliente deve esperar um instante e tentar de novo.
- **Limites:** em 15 minutos, 5 falhas de login por IP e e-mail, 30 falhas por IP e 10 cadastros por IP. A contagem fica em memória e vale para uma única instância.
- **IP do visitante:** `X-Forwarded-For` pode ser forjado, então só vale quando a requisição traz em `X-Origin-Secret` o valor de `ORIGIN_SECRET`, que o site publicado acrescenta. Com o segredo configurado, quem chama a API sem passar pelo site divide um único limite. Sem ele, conta o IP da conexão.
- **Origem:** não há CORS. O frontend deve acessar a API pela mesma origem, por proxy.

O catálogo, o health, o Swagger e o webhook do Stripe são públicos; as demais rotas exigem login. Um access token inválido no cabeçalho recebe 401 mesmo em rotas públicas, exceto em `/api/auth`.

### Pedidos

Todas as rotas exigem `Authorization: Bearer`.

| Endpoint | Sucesso | Erros |
| --- | --- | --- |
| `POST /api/orders` | 201, ou 200 se a mesma `Idempotency-Key` já criou o pedido | 400, 404 (produto), 409, 422, 502, 503 |
| `GET /api/orders?page=0&size=12` | 200, do mais recente ao mais antigo | 400 |
| `GET /api/orders/{id}` | 200 | 404 (inexistente ou de outro usuário) |

O corpo leva só os produtos e as quantidades. Nome, preço e total vêm sempre do banco. São até 50 itens por pedido e 10 unidades por produto; itens repetidos são somados.

```json
{ "items": [{ "productId": 3, "quantity": 2 }] }
```

```json
{
  "id": 1,
  "status": "PENDING",
  "total": 399.98,
  "items": [
    { "productId": 3, "title": "Teclado Mecânico Gamer HyperX Alloy", "unitPrice": 199.99, "quantity": 2, "subtotal": 399.98 }
  ],
  "createdAt": "2026-12-23T14:16:25Z",
  "paidAt": null,
  "checkoutUrl": "https://checkout.stripe.com/...",
  "checkoutExpiresAt": "2026-12-23T14:51:25Z",
  "paymentIssue": null
}
```

- **Status:** `PENDING`, `PAID` ou `CANCELED`. O estoque é reservado na criação e devolvido no cancelamento.
- **`checkoutUrl`:** página de pagamento, presente só enquanto o pedido pode ser pago (35 minutos).
- **`Idempotency-Key`:** opcional, mas recomendada. Gere um valor por tentativa de compra e repita-o ao tentar de novo. A mesma chave com outros itens recebe 422.
- **409:** `Estoque insuficiente` traz `productId`; `Pedido em processamento` traz `Retry-After` e pede nova tentativa com a mesma chave.
- **502:** o Stripe falhou, o pedido foi cancelado e o estoque, devolvido. A mesma chave pode ser usada de novo.
- **`paymentIssue`:** um pagamento recebido precisa de análise manual e possível reembolso no Stripe. `PAID_AFTER_CANCELLATION` indica pagamento de pedido já cancelado; `PAYMENT_MISMATCH`, valor, moeda ou sessão diferentes. O caso também gera um erro no log, e os dados ficam em `payment_events`.

### Pagamento com Stripe

A aplicação só aceita chaves de teste. Sem as chaves ela sobe normalmente, e criar pedidos responde 503.

1. No Dashboard do Stripe, em modo de teste, copie a chave secreta para `STRIPE_SECRET_KEY` no `.env`.
2. Com a [Stripe CLI](https://docs.stripe.com/stripe-cli), encaminhe os eventos para a API:

   ```bash
   stripe listen --events checkout.session.completed,checkout.session.expired --forward-to localhost:8080/api/webhooks/stripe
   ```

3. Copie o segredo mostrado (`whsec_...`) para `STRIPE_WEBHOOK_SECRET` e reinicie a aplicação.

Depois do pagamento, o Stripe envia o cliente para `FRONTEND_URL/orders/{id}?checkout=success`, ou `?checkout=canceled` se ele desistir. Esse retorno não confirma nada: só o webhook assinado marca o pedido como pago, e isso pode levar alguns segundos.

A cada minuto a aplicação cancela pedidos que ficaram sem página de pagamento por uma queda e consulta no Stripe os que expiraram sem aviso.

### Erros

Os erros seguem o padrão Problem Details (RFC 9457), com `Content-Type: application/problem+json`. Parâmetros inválidos retornam 400 com a lista `errors`; produto inexistente retorna 404. Os erros de autenticação (401) e de permissão (403) usam o mesmo formato.

```json
{
  "title": "Parâmetros inválidos",
  "status": 400,
  "detail": "Um ou mais parâmetros da requisição são inválidos.",
  "errors": [{ "name": "size", "message": "deve ser menor ou igual a 100" }]
}
```

## Publicação

O `render.yaml` descreve o serviço no Render, e o `Dockerfile` gera a imagem. Os dois consideram a instância gratuita, com 512 MB e pouca CPU:

- **Início:** o build sobe a aplicação uma vez, sem banco, e grava as classes carregadas (CDS), para que ela inicie mais rápido.
- **Memória:** heap, metaspace e cache de código têm limites fixos.
- **Health check:** `/actuator/health/liveness` não consulta o banco, para que uma falha nele não reinicie a aplicação.

```bash
docker build -t luizshop-api .
```

## Testes

```bash
./mvnw test      # testes sem Docker
./mvnw verify    # todos, incluindo integração com PostgreSQL real (requer Docker)
```

## Estrutura

```
src/main/java/com/luizshop/api
├── auth      # cadastro, login, sessões e configuração de segurança
├── order     # pedidos, reserva de estoque e recuperação de pendentes
├── payment   # integração com o Stripe e webhook
├── product   # catálogo: controller, service, repository, entidade e DTO
└── shared    # paginação, erros e configuração do OpenAPI
src/main/resources/db/migration   # migrations do Flyway
```
