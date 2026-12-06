package com.garagemate.api.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeIn;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Contact;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.servers.Server;
import org.springframework.context.annotation.Configuration;

/**
 * SpringDoc OpenAPI configuration.
 *
 * Defines the JWT Bearer security scheme so the Swagger UI
 * "Authorize" button accepts an access token.
 *
 * UI:       http://localhost:5000/swagger-ui/index.html
 * API docs: http://localhost:5000/v3/api-docs
 *
 * Both paths are already in SecurityConfig.permitAll() so no authentication
 * is required to browse the documentation.
 *
 * The security requirement is applied globally — every endpoint shows the
 * lock icon in the UI. Individually public endpoints (forgot-password,
 * register, etc.) already work without a token; the scheme declaration does
 * not block them, it only enables the Authorize button.
 */
@Configuration
@OpenAPIDefinition(
        info = @Info(
                title = "GarageMate API",
                version = "1.0",
                description = "GarageMate — Roadside Assistance Platform REST API",
                contact = @Contact(name = "GarageMate", url = "http://localhost:5173")
        ),
        servers = {
                @Server(url = "http://localhost:5000", description = "Local dev"),
        },
        security = @SecurityRequirement(name = "bearerAuth")
)
@SecurityScheme(
        name = "bearerAuth",
        type = SecuritySchemeType.HTTP,
        scheme = "bearer",
        bearerFormat = "JWT",
        in = SecuritySchemeIn.HEADER,
        description = "Paste the access token returned by /api/auth/login"
)
public class OpenApiConfig {
    // Bean-free — all configuration is via annotations consumed by SpringDoc
}
