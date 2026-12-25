package com.ticketbooking.event;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.ticketbooking.IntegrationTest;
import com.ticketbooking.TestTokens;

/** The events an admin hosts, and the events a user has booked. */
@IntegrationTest
class MyEventsApiTests {

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JwtEncoder jwtEncoder;

	private long admin;

	private long asha;

	@BeforeEach
	void createUsers() {
		admin = insertUser("ADMIN");
		asha = insertUser("USER");
	}

	@AfterEach
	void deleteBookingsAndEvents() {
		for (String table : List.of("bookings", "seats", "events")) {
			jdbc.update("DELETE FROM " + table);
		}
	}

	@Test
	void createdEventIsListedForItsHostOnly() {
		var created = mvc.post()
			.uri("/api/v1/events")
			.header(HttpHeaders.AUTHORIZATION, bearer(admin, "ADMIN"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
					{"name": "Concert", "venue": "Main Hall", "starts_at": "%s", "icon_code": "MUSIC",
					"rows": [{"label": "A", "seat_count": 1, "price_paise": 50000}]}"""
				.formatted(Instant.now().plus(Duration.ofDays(1))))
			.exchange();
		assertThat(created).hasStatus(201);

		assertNames(get("hosted", admin, "ADMIN"), "Concert");
		assertNames(get("hosted", insertUser("ADMIN"), "ADMIN"));
	}

	/** Such as when the first answer was lost on the way back. */
	@Test
	void retryingWithTheSameKeyCreatesOneEvent() {
		var startsAt = Instant.now().plus(Duration.ofDays(1));

		var first = createWithKey("key-1", "Concert", startsAt);
		var retry = createWithKey("key-1", "Concert", startsAt);

		assertThat(first).hasStatus(201);
		assertThat(retry).hasStatus(201);
		assertThat(bodyOf(retry)).isEqualTo(bodyOf(first));
		assertNames(get("hosted", admin, "ADMIN"), "Concert");

		assertThat(createWithKey("key-1", "Another concert", startsAt)).hasStatus(409);
		assertThat(createWithKey("key-2", "Concert", startsAt)).hasStatus(201);
		assertNames(get("hosted", admin, "ADMIN"), "Concert", "Concert");
	}

	private MvcTestResult createWithKey(String key, String name, Instant startsAt) {
		return mvc.post()
			.uri("/api/v1/events")
			.header(HttpHeaders.AUTHORIZATION, bearer(admin, "ADMIN"))
			.header("Idempotency-Key", key)
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
					{"name": "%s", "venue": "Main Hall", "starts_at": "%s", "icon_code": "MUSIC",
					"rows": [{"label": "A", "seat_count": 1, "price_paise": 50000}]}""".formatted(name, startsAt))
			.exchange();
	}

	private static String bodyOf(MvcTestResult result) {
		return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
	}

	@Test
	void hostedListsUpcomingEventsSoonestFirst() {
		insertEvent("Later", "2 days", admin);
		insertEvent("Sooner", "1 day", admin);
		insertEvent("Over", "-1 day", admin);
		insertEvent("Created before hosts were recorded", "1 day", null);

		assertNames(get("hosted", admin, "ADMIN"), "Sooner", "Later");
	}

	@Test
	void hostedIsForAdminsOnly() {
		assertThat(get("hosted", asha, "USER")).hasStatus(403);
		assertThat(mvc.get().uri("/api/v1/events/hosted")).hasStatus(401);
	}

	@Test
	void bookedListsConfirmedBookingsAndRunningHolds() {
		insertBooking(insertEvent("Paid", "2 days", admin), asha, "CONFIRMED", "-1 hour");
		insertBooking(insertEvent("Held", "1 day", admin), asha, "PENDING", "5 minutes");
		insertBooking(insertEvent("Hold ended", "1 day", admin), asha, "PENDING", "-1 second");
		insertBooking(insertEvent("Cancelled", "1 day", admin), asha, "CANCELLED", "5 minutes");
		insertBooking(insertEvent("Expired", "1 day", admin), asha, "EXPIRED", "-1 hour");
		insertBooking(insertEvent("Over", "-1 day", admin), asha, "CONFIRMED", "-2 days");
		insertBooking(insertEvent("Someone else's", "1 day", admin), insertUser("USER"), "CONFIRMED", "-1 hour");

		assertNames(get("booked", asha, "USER"), "Held", "Paid");
	}

	@Test
	void eventBookedTwiceIsListedAndCountedOnce() {
		long event = insertEvent("Concert", "1 day", admin);
		insertBooking(event, asha, "CONFIRMED", "-1 hour");
		insertBooking(event, asha, "CONFIRMED", "-1 hour");

		var booked = get("booked", asha, "USER");
		assertNames(booked, "Concert");
		assertThat(booked).bodyJson().extractingPath("$.total_count").isEqualTo(1);
	}

	@Test
	void bookedNeedsALogin() {
		assertThat(mvc.get().uri("/api/v1/events/booked")).hasStatus(401);
	}

	private MvcTestResult get(String list, long userId, String role) {
		return mvc.get()
			.uri("/api/v1/events/" + list)
			.header(HttpHeaders.AUTHORIZATION, bearer(userId, role))
			.exchange();
	}

	private static void assertNames(MvcTestResult result, String... names) {
		assertThat(result).hasStatusOk();
		assertThat(result).bodyJson().extractingPath("$.items[*].name").asArray().containsExactly((Object[]) names);
	}

	private String bearer(long userId, String role) {
		return "Bearer " + TestTokens.create(jwtEncoder, userId, role, Instant.now().plusSeconds(60));
	}

	private long insertUser(String role) {
		return jdbc.queryForObject("INSERT INTO users (email, password_hash, role) VALUES (?, 'unused', ?) RETURNING id",
				Long.class, UUID.randomUUID() + "@example.com", role);
	}

	private long insertEvent(String name, String startsIn, Long createdBy) {
		return jdbc.queryForObject("""
				INSERT INTO events (name, venue, starts_at, icon_code, created_by)
				VALUES (?, 'Main Hall', now() + ?::interval, 'MUSIC', ?) RETURNING id""", Long.class, name, startsIn,
				createdBy);
	}

	private void insertBooking(long eventId, long userId, String status, String expiresIn) {
		jdbc.update("""
				INSERT INTO bookings (user_id, event_id, status, total_paise, expires_at)
				VALUES (?, ?, ?, 0, now() + ?::interval)""", userId, eventId, status, expiresIn);
	}

}
