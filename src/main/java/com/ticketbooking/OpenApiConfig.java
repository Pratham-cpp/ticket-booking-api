package com.ticketbooking;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.core.jackson.ModelResolver;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import tools.jackson.databind.json.JsonMapper;

/** Settings for the generated API docs, shown at /swagger-ui.html. */
@Configuration
@OpenAPIDefinition(info = @Info(title = "Ticket booking API", version = "v1"))
@SecurityScheme(name = OpenApiConfig.BEARER, type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
public class OpenApiConfig {

	/** Put this on an endpoint so the docs show that it needs an access token. */
	public static final String BEARER = "bearer";

	/** Makes the docs use the same field names as the real JSON, such as starts_at. */
	@Bean
	ModelResolver modelResolver(JsonMapper jsonMapper) {
		return new ModelResolver(jsonMapper);
	}

}
