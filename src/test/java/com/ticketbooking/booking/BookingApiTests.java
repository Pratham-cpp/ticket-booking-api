package com.ticketbooking.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.ticketbooking.IntegrationTest;
import com.ticketbooking.TestTokens;

/**
 * Not rolled back by the test, because the app's own rollback is what we are checking. Data
 * is deleted after each test instead.
 */
@IntegrationTest
class BookingApiTests {

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JwtEncoder jwtEncoder;

	private String token;

	private long eventId;

	private long seatA1;

	private long seatA2;

	@BeforeEach
	void createUserEventAndSeats() {
		token = newUserToken();
		eventId = insertEvent("1 day");
		seatA1 = insertSeat(eventId, "A1", 50000);
		seatA2 = insertSeat(eventId, "A2", 30000);
	}

	@AfterEach
	void deleteBookingsAndEvents() {
		for (String table : new String[] { "booking_seats", "bookings", "seats", "events" }) {
			jdbc.update("DELETE FROM " + table);
		}
	}

	@Test
	void booksOneSeat() {
		var result = book(token, eventId, seatA1);

		assertThat(result).hasStatus(HttpStatus.CREATED);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("PENDING");
		assertThat(result).bodyJson().extractingPath("$.total_paise").isEqualTo(50000);
		assertThat(result).bodyJson().extractingPath("$.seats[*].label").asArray().containsExactly("A1");
		assertThat(statusOf(seatA1)).isEqualTo("HELD");
		assertThat(statusOf(seatA2)).isEqualTo("AVAILABLE");
	}

	@Test
	void booksSeveralSeats() {
		var result = book(token, eventId, seatA1, seatA2);

		assertThat(result).hasStatus(HttpStatus.CREATED);
		assertThat(result).bodyJson().extractingPath("$.total_paise").isEqualTo(80000);
		assertThat(statusOf(seatA1)).isEqualTo("HELD");
		assertThat(statusOf(seatA2)).isEqualTo("HELD");
		assertThat(count("booking_seats")).isEqualTo(2);
	}

	@Test
	void holdLastsFiveMinutesAndMatchesTheBooking() {
		book(token, eventId, seatA1);

		var heldUntil = jdbc.queryForObject("SELECT held_until FROM seats WHERE id = ?", Timestamp.class, seatA1);
		var expiresAt = jdbc.queryForObject("SELECT expires_at FROM bookings", Timestamp.class);
		assertThat(heldUntil).isEqualTo(expiresAt);
		assertThat(heldUntil.toInstant()).isBetween(Instant.now().plusSeconds(270), Instant.now().plusSeconds(300));
	}

	@Test
	void rejectsSeatHeldBySomeoneElse() {
		book(token, eventId, seatA1);

		assertThat(book(newUserToken(), eventId, seatA1)).hasStatus(HttpStatus.CONFLICT);
		assertThat(count("bookings")).isEqualTo(1);
	}

	@Test
	void holdsNothingWhenOneSeatIsTaken() {
		book(token, eventId, seatA2);

		assertThat(book(newUserToken(), eventId, seatA1, seatA2)).hasStatus(HttpStatus.CONFLICT);

		assertThat(statusOf(seatA1)).isEqualTo("AVAILABLE");
		assertThat(count("bookings")).isEqualTo(1);
	}

	@Test
	void expiredHoldCanBeClaimedAgain() {
		setSeat(seatA1, "HELD", "-1 second");

		assertThat(book(token, eventId, seatA1)).hasStatus(HttpStatus.CREATED);
	}

	@Test
	void bookedSeatIsNeverClaimedEvenIfItsOldHoldTimeHasPassed() {
		setSeat(seatA1, "BOOKED", "-1 second");

		assertThat(book(token, eventId, seatA1)).hasStatus(HttpStatus.CONFLICT);
		assertThat(statusOf(seatA1)).isEqualTo("BOOKED");
	}

	@Test
	void rejectsUnknownSeatsAndSeatsOfAnotherEvent() {
		long otherSeat = insertSeat(insertEvent("1 day"), "A1", 50000);

		assertThat(book(token, eventId, otherSeat)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(book(token, eventId, 999999)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(book(token, 999999, seatA1)).hasStatus(HttpStatus.NOT_FOUND);
	}

	@Test
	void rejectsEventThatHasStarted() {
		long started = insertEvent("-1 minute");

		assertThat(book(token, started, insertSeat(started, "A1", 50000))).hasStatus(HttpStatus.CONFLICT);
	}

	@Test
	void rejectsMissingLoginAndBadSeatLists() {
		assertThat(book(null, eventId, seatA1)).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(book(token, eventId)).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(book(token, eventId, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11)).hasStatus(HttpStatus.BAD_REQUEST);
	}

	private MvcTestResult book(String token, long eventId, long... seatIds) {
		var request = mvc.post().uri("/api/v1/bookings").contentType(MediaType.APPLICATION_JSON).content("""
				{"event_id": %d, "seat_ids": %s}""".formatted(eventId, Arrays.toString(seatIds)));
		if (token != null) {
			request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		}
		return request.exchange();
	}

	private String newUserToken() {
		long userId = jdbc.queryForObject("""
				INSERT INTO users (email, password_hash, role) VALUES (?, 'unused', 'USER')
				RETURNING id""", Long.class, UUID.randomUUID() + "@example.com");
		return TestTokens.create(jwtEncoder, userId, "USER", Instant.now().plusSeconds(60));
	}

	private long insertEvent(String startsIn) {
		return jdbc.queryForObject("""
				INSERT INTO events (name, venue, starts_at, icon_code)
				VALUES ('Concert', 'Main Hall', now() + ?::interval, 'MUSIC')
				RETURNING id""", Long.class, startsIn);
	}

	private long insertSeat(long eventId, String label, long pricePaise) {
		return jdbc.queryForObject("INSERT INTO seats (event_id, label, price_paise) VALUES (?, ?, ?) RETURNING id",
				Long.class, eventId, label, pricePaise);
	}

	private void setSeat(long seatId, String status, String heldFor) {
		jdbc.update("UPDATE seats SET status = ?, held_until = now() + ?::interval WHERE id = ?", status, heldFor,
				seatId);
	}

	private String statusOf(long seatId) {
		return jdbc.queryForObject("SELECT status FROM seats WHERE id = ?", String.class, seatId);
	}

	private long count(String table) {
		return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
	}

}
