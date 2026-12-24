package com.ticketbooking.event;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.annotation.Transactional;

import com.ticketbooking.IntegrationTest;
import com.ticketbooking.TestTokens;

/** Each test's data is rolled back. Tokens are real, so the real security rules run. */
@IntegrationTest
@Transactional
class EventApiTests {

	private static final String TWO_ROWS = """
			[{"label": "A", "seat_count": 2, "price_paise": 50000}, {"label": "B", "seat_count": 1, "price_paise": 30000}]""";

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JwtEncoder jwtEncoder;

	@Test
	void adminCreatesEventWithSeats() {
		var result = create(token("ADMIN"), "Concert", "MUSIC", TWO_ROWS);

		assertThat(result).hasStatus(HttpStatus.CREATED);
		assertThat(result).bodyJson().extractingPath("$.icon_code").isEqualTo("MUSIC");

		long id = jdbc.queryForObject("SELECT max(id) FROM events", Long.class);
		var seats = mvc.get().uri("/api/v1/events/{id}/seats", id).exchange();
		assertThat(seats).hasStatusOk();
		assertThat(seats).bodyJson().extractingPath("$[*].label").asArray().containsExactly("A1", "A2", "B1");
		assertThat(seats).bodyJson().extractingPath("$[*].price_paise").asArray().containsExactly(50000, 50000, 30000);
		assertThat(seats).bodyJson()
			.extractingPath("$[*].status")
			.asArray()
			.containsExactly("AVAILABLE", "AVAILABLE", "AVAILABLE");
	}

	@Test
	void onlyAdminsCanCreateEvents() {
		assertThat(create(token("USER"), "Concert", "MUSIC", TWO_ROWS)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(create(null, "Concert", "MUSIC", TWO_ROWS)).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void expiredOrForgedTokensAreRejected() {
		String valid = token("ADMIN");
		String forged = valid.substring(0, valid.lastIndexOf('.') + 1) + "x".repeat(43);

		assertThat(create(token("ADMIN", Instant.now().minus(Duration.ofMinutes(5))), "Concert", "MUSIC", TWO_ROWS))
			.hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(create(forged, "Concert", "MUSIC", TWO_ROWS)).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void rejectsInvalidEvents() {
		String admin = token("ADMIN");

		assertThat(create(admin, "", "MUSIC", TWO_ROWS)).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(create(admin, "Concert", "UNKNOWN", TWO_ROWS)).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(create(admin, "Concert", "MUSIC", "[]")).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(create(admin, "Concert", "MUSIC", """
				[{"label": "A", "seat_count": 1, "price_paise": -1}]""")).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(create(admin, "Concert", "MUSIC", """
				[{"label": "A", "seat_count": 1, "price_paise": 1}, {"label": "A", "seat_count": 1, "price_paise": 1}]"""))
			.hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM events", Long.class)).isZero();
	}

	@Test
	void listsUpcomingEventsInOrderWithTotal() {
		insertEvent("Later", "2 days");
		insertEvent("Past", "-1 days");
		insertEvent("Sooner", "1 day");
		insertEvent("Latest", "3 days");

		var first = list("?page=0&size=2");
		assertThat(first).bodyJson().extractingPath("$.items[*].name").asArray().containsExactly("Sooner", "Later");
		assertThat(first).bodyJson().extractingPath("$.total_count").isEqualTo(3);
		assertThat(first).bodyJson()
			.extractingPath("$.items[0]")
			.asMap()
			.containsOnlyKeys("id", "name", "icon_code", "venue", "starts_at");

		var second = list("?page=1&size=2");
		assertThat(second).bodyJson().extractingPath("$.items[*].name").asArray().containsExactly("Latest");
		assertThat(second).bodyJson().extractingPath("$.total_count").isEqualTo(3);
	}

	@Test
	void capsPageSizeAndRejectsBadPaging() {
		for (int i = 0; i < 51; i++) {
			insertEvent("Event " + i, "1 day");
		}

		assertThat(list("?size=1000")).bodyJson().extractingPath("$.items").asArray().hasSize(50);
		assertThat(list("")).bodyJson().extractingPath("$.items").asArray().hasSize(20);
		assertThat(list("?page=-1")).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(list("?page=2000000000&size=50")).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(list("?size=0")).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(list("?size=abc")).hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void seatWithEndedHoldIsShownAsAvailable() {
		insertEvent("Concert", "1 day");
		long id = jdbc.queryForObject("SELECT max(id) FROM events", Long.class);
		jdbc.update("""
				INSERT INTO seats (event_id, label, price_paise, status, held_until)
				VALUES (?, 'A1', 1, 'HELD', now() - interval '1 minute'), (?, 'A2', 1, 'HELD', now() + interval '1 minute')
				""", id, id);

		var seats = mvc.get().uri("/api/v1/events/{id}/seats", id).exchange();

		assertThat(seats).bodyJson().extractingPath("$[*].status").asArray().containsExactly("AVAILABLE", "HELD");
	}

	@Test
	void seatsOfUnknownEventAreNotFound() {
		assertThat(mvc.get().uri("/api/v1/events/999999/seats").exchange()).hasStatus(HttpStatus.NOT_FOUND);
	}

	@Test
	void docsDescribeTheRealPathsAndFieldNames() {
		var docs = mvc.get().uri("/v3/api-docs").exchange();

		assertThat(docs).hasStatusOk();
		assertThat(docs).bodyJson()
			.extractingPath("$.paths")
			.asMap()
			.containsOnlyKeys("/api/v1/auth/signup", "/api/v1/auth/login", "/api/v1/auth/refresh",
					"/api/v1/auth/logout", "/api/v1/events", "/api/v1/events/hosted", "/api/v1/events/booked",
					"/api/v1/events/{id}", "/api/v1/events/{id}/seats", "/api/v1/bookings", "/api/v1/bookings/{id}",
					"/api/v1/bookings/{id}/confirm", "/api/v1/bookings/{id}/cancel");
		assertThat(docs).bodyJson()
			.extractingPath("$.components.schemas.EventResponse.properties")
			.asMap()
			.containsOnlyKeys("id", "name", "icon_code", "venue", "starts_at");
	}

	private MvcTestResult create(String token, String name, String icon, String rows) {
		var request = mvc.post().uri("/api/v1/events").contentType(MediaType.APPLICATION_JSON).content("""
				{"name": "%s", "venue": "Main Hall", "starts_at": "%s", "icon_code": "%s", "rows": %s}"""
			.formatted(name, Instant.now().plus(Duration.ofDays(1)), icon, rows));
		if (token != null) {
			request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		}
		return request.exchange();
	}

	private MvcTestResult list(String query) {
		return mvc.get().uri("/api/v1/events" + query).exchange();
	}

	private void insertEvent(String name, String startsIn) {
		jdbc.update("""
				INSERT INTO events (name, venue, starts_at, icon_code)
				VALUES (?, 'Main Hall', now() + ?::interval, 'MUSIC')""", name, startsIn);
	}

	private String token(String role) {
		return token(role, Instant.now().plusSeconds(60));
	}

	private String token(String role, Instant expiresAt) {
		return TestTokens.create(jwtEncoder, 1, role, expiresAt);
	}

}
