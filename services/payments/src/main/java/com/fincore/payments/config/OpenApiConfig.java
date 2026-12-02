package com.fincore.payments.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.context.annotation.Configuration;

/** OpenAPI 3 + Swagger UI JWT Bearer configuration (FR-PLT-008, FR-UI-001). */
@Configuration
@OpenAPIDefinition(
    info =
        @Info(
            title = "FinCore Payments API",
            version = "v1",
            description =
                "Double-entry PEN payments, wallets, deposits, and MVP accounts lifecycle."))
@SecurityScheme(
    name = "bearer-jwt",
    type = SecuritySchemeType.HTTP,
    scheme = "bearer",
    bearerFormat = "JWT")
public class OpenApiConfig {}
