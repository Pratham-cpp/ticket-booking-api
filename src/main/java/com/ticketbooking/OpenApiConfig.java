package com.ticketbooking;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;

import io.swagger.v3.core.jackson.ModelResolver;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import tools.jackson.databind.json.JsonMapper;

/** Settings for the generated API docs, shown at /swagger-ui.html. */
@Configuration
@OpenAPIDefinition(info = @Info(title = "Ticket booking API", version = "v1", description = """
		Browse events, hold seats for 5 minutes, and pay for them (the payment is simulated).

		Every error has the same shape: a title, a status, and a detail that can be shown to a person. \
		If the input was wrong, "errors" names each wrong field. The X-Request-Id header of every answer \
		finds that request in the logs."""))
@SecurityScheme(name = OpenApiConfig.BEARER, type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT",
		description = "The access_token from POST /api/v1/auth/login")
public class OpenApiConfig {

	/** Put this on an endpoint so the docs show that it needs an access token. */
	public static final String BEARER = "bearer";

	/** Makes the docs use the same field names as the real JSON, such as starts_at. */
	@Bean
	ModelResolver modelResolver(JsonMapper jsonMapper) {
		return new ModelResolver(jsonMapper);
	}

	/**
	 * Adds the errors that many endpoints share, and an example to every error. Each endpoint only
	 * describes the errors that are special to it.
	 */
	@Bean
	OpenApiCustomizer errorDocs() {
		return api -> {
			api.getComponents().addSchemas("Problem", problemSchema());
			api.getPaths().values().forEach(path -> path.readOperations().forEach(operation -> {
				var responses = operation.getResponses();
				if (hasInput(operation)) {
					responses.putIfAbsent("400", new ApiResponse().description("Some of the input is not valid."));
				}
				if (operation.getSecurity() != null && !operation.getSecurity().isEmpty()) {
					responses.putIfAbsent("401", new ApiResponse().description("Log in first."));
				}
				responses.forEach((status, response) -> {
					if (status.compareTo("400") >= 0) {
						response.setContent(errorContent(api, operation, status, response.getDescription()));
					}
				});
			}));
		};
	}

	private static boolean hasInput(Operation operation) {
		return operation.getRequestBody() != null
				|| operation.getParameters() != null && !operation.getParameters().isEmpty();
	}

	private static Content errorContent(OpenAPI api, Operation operation, String status, String detail) {
		var example = new LinkedHashMap<String, Object>();
		example.put("title", HttpStatus.valueOf(Integer.parseInt(status)).getReasonPhrase());
		example.put("status", Integer.parseInt(status));
		example.put("detail", detail);
		if (status.equals("400")) {
			example.put("errors", List.of(new TreeMap<>(Map.of("field", someField(api, operation), "message", "must not be null"))));
		}
		var schema = new Schema<>().$ref("#/components/schemas/Problem");
		return new Content().addMediaType("application/problem+json", new MediaType().schema(schema).example(example));
	}

	/** A field this endpoint really has, so the example makes sense. */
	private static String someField(OpenAPI api, Operation operation) {
		if (operation.getRequestBody() == null) {
			return operation.getParameters().getLast().getName();
		}
		var ref = operation.getRequestBody().getContent().values().iterator().next().getSchema().get$ref();
		var body = api.getComponents().getSchemas().get(ref.substring(ref.lastIndexOf('/') + 1));
		return body.getProperties().keySet().iterator().next().toString();
	}

	private static Schema<?> problemSchema() {
		var error = new ObjectSchema().addProperty("field", new StringSchema().example("email"))
			.addProperty("message", new StringSchema().example("must be a well-formed email address"));
		return new ObjectSchema().addProperty("title", new StringSchema().example("Bad Request"))
			.addProperty("status", new IntegerSchema().example(400))
			.addProperty("detail", new StringSchema().example("Some of the input is not valid."))
			.addProperty("errors", new ArraySchema().items(error).description("Only if fields of the input are wrong"));
	}

}
