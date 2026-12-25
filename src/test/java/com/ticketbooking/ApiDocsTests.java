package com.ticketbooking;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.UnsupportedEncodingException;
import java.util.ArrayList;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Checks the docs of every endpoint, so a new one cannot be added without examples. */
@IntegrationTest
class ApiDocsTests {

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private JsonMapper json;

	private JsonNode docs;

	@BeforeEach
	void readDocs() throws UnsupportedEncodingException {
		docs = json.readTree(mvc.get().uri("/v3/api-docs").exchange().getResponse().getContentAsString());
	}

	/** Swagger builds the examples of requests and answers from these. */
	@Test
	void everyFieldHasAnExample() {
		var missing = new ArrayList<String>();
		docs.at("/components/schemas").properties().forEach(schema -> schema.getValue()
			.path("properties")
			.properties()
			.forEach(field -> {
				var value = field.getValue();
				if (!value.has("example") && !value.has("$ref") && !value.at("/items").has("$ref")
						&& !value.at("/items").has("properties")) {
					missing.add(schema.getKey() + "." + field.getKey());
				}
			}));

		assertThat(missing).isEmpty();
	}

	@Test
	void everyEndpointIsExplainedAndEveryErrorHasAnExample() {
		var problems = new ArrayList<String>();
		docs.path("paths").properties().forEach(path -> path.getValue().properties().forEach(operation -> {
			var name = operation.getKey() + " " + path.getKey();
			var responses = operation.getValue().path("responses");
			if (operation.getValue().path("summary").asString("").isBlank()) {
				problems.add(name + " has no summary");
			}
			// 204 means "done, nothing to say", so it has no body to describe.
			if (!responses.has("204") && !responses.path("200").at("/content/application~1json").has("schema")
					&& !responses.path("201").at("/content/application~1json").has("schema")) {
				problems.add(name + " does not describe its success answer");
			}
			responses.properties().forEach(response -> {
				if (response.getKey().startsWith("4")
						&& !response.getValue().at("/content/application~1problem+json").has("example")) {
					problems.add(name + " " + response.getKey() + " has no example");
				}
			});
			if (operation.getValue().has("security") && !responses.has("401")) {
				problems.add(name + " does not mention 401");
			}
		}));

		assertThat(problems).isEmpty();
	}

}
