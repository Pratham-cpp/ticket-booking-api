package com.ticketbooking.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.ticketbooking.IntegrationTest;
import com.ticketbooking.TestTokens;

/** Every error must have the same shape, and wrong input must say which field is wrong. */
@IntegrationTest
class ApiErrorTests {

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private JwtEncoder jwtEncoder;

	@Test
	void everyErrorHasTheSameShape() {
		var user = token("USER", 60);

		assertProblem(send(HttpMethod.GET, "/api/v1/bookings", null, null), 401, "Log in first.");
		assertProblem(send(HttpMethod.GET, "/api/v1/bookings", token("USER", -300), null), 401,
				"Your login has expired. Log in again.");
		assertProblem(send(HttpMethod.GET, "/api/v1/events/hosted", user, null), 403,
				"Your account is not allowed to do this.");
		assertProblem(send(HttpMethod.GET, "/api/v1/events/999999", null, null), 404, "Event not found");
		assertProblem(send(HttpMethod.GET, "/api/v1/nothing", user, null), 404, "There is nothing at this address.");
		assertProblem(send(HttpMethod.PUT, "/api/v1/events", user, null), 405, "Method 'PUT' is not supported.");
		assertProblem(send(HttpMethod.POST, "/api/v1/auth/login", null, "not json"), 400,
				"The request body is missing or is not valid JSON.");
	}

	@Test
	void refusedLoginsKeepTheHeaderTheStandardRequires() {
		assertThat(send(HttpMethod.GET, "/api/v1/bookings", null, null).getResponse()
			.getHeader(HttpHeaders.WWW_AUTHENTICATE)).startsWith("Bearer");
	}

	@Test
	void wrongFieldsInTheBodyAreNamed() {
		var signup = send(HttpMethod.POST, "/api/v1/auth/signup", null, """
				{"email": "asha", "password": "short"}""");

		assertProblem(signup, 400, "Some of the input is not valid.");
		assertErrors(signup, "email: must be a well-formed email address",
				"password: must be 8 to 72 characters long");
	}

	@Test
	void nestedFieldsUseTheNamesFromTheJson() {
		var event = send(HttpMethod.POST, "/api/v1/events", token("ADMIN", 60), """
				{"name": "Concert", "venue": " ", "starts_at": "2020-01-01T00:00:00Z", "icon_code": "MUSIC",
				"rows": [{"label": "a1", "seat_count": 0, "price_paise": 1}]}""");

		assertErrors(event, "venue: must not be blank", "starts_at: must be a future date",
				"rows[0].label: must be 1 to 3 capital letters",
				"rows[0].seat_count: must be greater than or equal to 1");
	}

	@Test
	void wrongTypesAreNamedToo() {
		var event = send(HttpMethod.POST, "/api/v1/events", token("ADMIN", 60), """
				{"name": "Concert", "venue": "Hall", "starts_at": "2099-01-01T00:00:00Z", "icon_code": "MUSIC",
				"rows": [{"label": "A", "seat_count": "many", "price_paise": 1}]}""");

		assertErrors(event, "rows[0].seat_count: has a value that is not allowed here");
	}

	@Test
	void wrongParametersAndHeadersAreNamed() {
		assertErrors(send(HttpMethod.GET, "/api/v1/events?page=-1", null, null),
				"page: must be greater than or equal to 0");

		var confirm = mvc.post()
			.uri("/api/v1/bookings/1/confirm")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token("USER", 60))
			.header("Idempotency-Key", "x".repeat(101))
			.exchange();
		assertErrors(confirm, "Idempotency-Key: size must be between 0 and 100");
	}

	@Test
	void messagesStayInEnglish() {
		var result = mvc.get().uri("/api/v1/events?page=-1").header(HttpHeaders.ACCEPT_LANGUAGE, "de").exchange();

		assertErrors(result, "page: must be greater than or equal to 0");
	}

	private static void assertProblem(MvcTestResult result, int status, String detail) {
		assertThat(result).hasStatus(status).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo(status);
		assertThat(result).bodyJson().extractingPath("$.title").asString().isNotBlank();
		assertThat(result).bodyJson().extractingPath("$.detail").isEqualTo(detail);
	}

	/** Compares "field: message" pairs, in any order. */
	private static void assertErrors(MvcTestResult result, String... expected) {
		assertThat(result).hasStatus(400);
		assertThat(result).bodyJson()
			.extractingPath("$.errors")
			.convertTo(ApiErrorHandler.FieldProblem[].class)
			.satisfies(errors -> assertThat(errors).extracting(error -> error.field() + ": " + error.message())
				.containsExactlyInAnyOrder(expected));
	}

	private MvcTestResult send(HttpMethod method, String uri, String token, String body) {
		var request = mvc.method(method).uri(uri);
		if (token != null) {
			request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		}
		if (body != null) {
			request.contentType(MediaType.APPLICATION_JSON).content(body);
		}
		return request.exchange();
	}

	private String token(String role, long secondsLeft) {
		return TestTokens.create(jwtEncoder, 1, role, Instant.now().plusSeconds(secondsLeft));
	}

}
