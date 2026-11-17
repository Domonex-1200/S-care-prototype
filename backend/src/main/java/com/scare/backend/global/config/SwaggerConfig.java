package com.scare.backend.global.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SwaggerConfig {

    private static final String BEARER_AUTH = "bearerAuth";

    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI()
                .info(new Info().title("S-care API 명세서").version("v1"))
                .components(new Components().addSecuritySchemes(BEARER_AUTH,
                        new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH));
    }

    @Bean
    public OpenApiCustomizer poseMeasurementsSchema() {
        return api -> {
            if (api.getComponents() == null || api.getComponents().getSchemas() == null) return;
            var request = api.getComponents().getSchemas().get("ExerciseRecordCreateRequest");
            if (request == null || request.getProperties() == null) return;
            // springdoc treats Jackson's JsonNode as a string without an explicit object schema.
            request.addProperty("poseMeasurements", new io.swagger.v3.oas.models.media.ObjectSchema()
                    .description("Optional schema-1 JSON object; requires sessionDetails. Do not encode as a string.")
                    .addProperty("schemaVersion", new io.swagger.v3.oas.models.media.IntegerSchema().example(1))
                    .addProperty("exerciseType", new io.swagger.v3.oas.models.media.StringSchema().example("SQUAT"))
                    .addProperty("measurementType", new io.swagger.v3.oas.models.media.StringSchema().example("REPETITIONS"))
                    .addProperty("sets", new io.swagger.v3.oas.models.media.ArraySchema()
                            .items(new io.swagger.v3.oas.models.media.ObjectSchema().additionalProperties(true))));
        };
    }

    @Bean
    public OpenApiCustomizer publicAuthEndpoints() {
        return openAPI -> {
            if (openAPI.getPaths() != null) {
                openAPI.getPaths().forEach((path, item) -> {
                    if (path.startsWith("/api/v1/auth/")) {
                        item.readOperations().forEach(operation -> operation.setSecurity(List.of()));
                    }
                });
            }
        };
    }
}
