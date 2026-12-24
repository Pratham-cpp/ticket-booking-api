package com.ticketbooking.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import com.ticketbooking.IntegrationTest;
import com.ticketbooking.TestTokens;

/** Checks who can reach each endpoint. It asks the app for its endpoints, so new ones are included. */
@IntegrationTest
class SecurityRulesTests {

	private static final Set<String> PUBLIC = Set.of("POST /api/v1/auth/signup", "POST /api/v1/auth/login",
			"POST /api/v1/auth/refresh", "POST /api/v1/auth/logout", "GET /api/v1/events", "GET /api/v1/events/{id}",
			"GET /api/v1/events/{id}/seats");

	private static final Set<String> ADMIN_ONLY = Set.of("POST /api/v1/events", "GET /api/v1/events/hosted");

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private JwtEncoder jwtEncoder;

	@Autowired
	@Qualifier("requestMappingHandlerMapping")
	private RequestMappingHandlerMapping mappings;

	/** If this fails for a new endpoint, decide whether it should really be public. */
	@Test
	void onlyTheListedEndpointsArePublic() {
		assertThat(endpointsNotAnswering(HttpStatus.UNAUTHORIZED, null)).isEqualTo(new TreeSet<>(PUBLIC));
	}

	/** Even the public ones refuse a bad token, so the UI always learns that it must refresh. */
	@Test
	void expiredTokensAreRefusedEverywhere() {
		var expired = TestTokens.create(jwtEncoder, 1, "ADMIN", Instant.now().minus(Duration.ofMinutes(5)));

		assertThat(endpointsNotAnswering(HttpStatus.UNAUTHORIZED, expired)).isEmpty();
	}

	@Test
	void usersAreRefusedOnlyByAdminEndpoints() {
		var user = TestTokens.create(jwtEncoder, 1, "USER", Instant.now().plusSeconds(60));
		var expected = endpoints();
		expected.removeAll(ADMIN_ONLY);

		assertThat(endpointsNotAnswering(HttpStatus.FORBIDDEN, user)).isEqualTo(expected);
	}

	/** Tells browsers to use only HTTPS for this site from now on. */
	@Test
	void httpsAnswersTellBrowsersToStayOnHttps() {
		var result = mvc.get().uri("/api/v1/events").secure(true).exchange();

		assertThat(result.getResponse().getHeader("Strict-Transport-Security")).contains("max-age=31536000");
	}

	private Set<String> endpointsNotAnswering(HttpStatus status, String token) {
		var found = endpoints();
		found.removeIf(endpoint -> call(endpoint, token).getResponse().getStatus() == status.value());
		return found;
	}

	/** Such as "GET /api/v1/events/{id}". */
	private Set<String> endpoints() {
		var found = new TreeSet<String>();
		mappings.getHandlerMethods().keySet().forEach(mapping -> {
			for (var path : mapping.getPatternValues()) {
				if (path.startsWith("/api/")) {
					mapping.getMethodsCondition().getMethods().forEach(method -> found.add(method + " " + path));
				}
			}
		});
		assertThat(found).containsAll(PUBLIC).containsAll(ADMIN_ONLY);
		return found;
	}

	/** Sends no body. The access rules are checked first, so 401 and 403 do not depend on it. */
	private MvcTestResult call(String endpoint, String token) {
		var parts = endpoint.split(" ");
		var request = mvc.method(HttpMethod.valueOf(parts[0])).uri(parts[1].replace("{id}", "999999"));
		if (token != null) {
			request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		}
		return request.exchange();
	}

}
