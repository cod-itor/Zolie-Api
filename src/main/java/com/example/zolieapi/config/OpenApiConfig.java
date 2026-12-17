package com.example.zolieapi.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    private static final String BEARER = "bearer";

    @Bean
    public ApiGuide apiGuide() {
        return ApiGuide.load();
    }

    @Bean
    public OpenAPI zolieOpenApi() {
        return new OpenAPI()
                .info(new Info().title("Zolie API").version("v1").description("Click **Authorize** and enter `dev:<name>` to test."))
                .components(new Components()
                        .addSecuritySchemes(BEARER, new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("Firebase ID token")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }
}
