package com.ticketbooking.auth;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.ticketbooking.IntegrationTest;

/** Checks which websites a browser will let call this API. */
@IntegrationTest
class CorsTests {

	private static final String UI = "https://ui.example.com";

	@Autowired
	private MockMvcTester mvc;

	/** Browsers ask permission first, without a token, so this must work without a login. */
	@Test
	void uiMaySendTokensAndIdempotencyKeys() {
		var result = preflight(UI);

		assertThat(result).hasStatusOk();
		assertThat(result).hasHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, UI);
		assertThat(result.getResponse().getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS))
			.containsIgnoringCase("authorization")
			.containsIgnoringCase("content-type")
			.containsIgnoringCase("idempotency-key");
	}

	@Test
	void otherWebsitesAreRefused() {
		var result = preflight("https://evil.example.com");

		assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(result).doesNotContainHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
	}

	/** Without the header on a 401, the UI could not see that it needs to refresh its token. */
	@Test
	void uiCanReadErrorsToo() {
		var result = mvc.get().uri("/api/v1/bookings").header(HttpHeaders.ORIGIN, UI).exchange();

		assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(result).hasHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, UI);
	}

	private MvcTestResult preflight(String origin) {
		return mvc.options()
			.uri("/api/v1/bookings/1/confirm")
			.header(HttpHeaders.ORIGIN, origin)
			.header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
			.header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type,idempotency-key")
			.exchange();
	}

}
