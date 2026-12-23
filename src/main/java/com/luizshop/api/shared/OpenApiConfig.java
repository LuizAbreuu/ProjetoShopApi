package com.luizshop.api.shared;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;

import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@OpenAPIDefinition(info = @Info(title = "LuizShop API", version = "v1", description = "API do e-commerce LuizShop"))
class OpenApiConfig {
}
