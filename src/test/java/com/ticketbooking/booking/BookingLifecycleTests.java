package com.ticketbooking.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.server.ResponseStatusException;

import com.ticketbooking.IntegrationTest;
import com.ticketbooking.TestTokens;

/** What can happen to a booking after its seats are held: confirm, cancel or expire. */
@IntegrationTest
class BookingLifecycleTests {

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private BookingService bookingService;

	@Autowired
	private BookingExpiryJob expiryJob;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JwtEncoder jwtEncoder;

	private long asha;

	private long ravi;

	private long eventId;

	private long seatId;

	@BeforeEach
	void createUsersEventAndSeat() {
		asha = insertUser();
		ravi = insertUser();
		eventId = jdbc.queryForObject("""
				INSERT INTO events (name, venue, starts_at, icon_code)
				VALUES ('Concert', 'Main Hall', now() + interval '1 day', 'MUSIC')
				RETURNING id""", Long.class);
		seatId = insertSeat("A1");
	}

	@AfterEach
	void deleteBookingsAndEvents() {
		for (String table : List.of("booking_seats", "bookings", "seats", "events")) {
			jdbc.update("DELETE FROM " + table);
		}
	}

	@Test
	void confirmMakesTheSeatPermanent() {
		long booking = book(asha, seatId);

		var result = post(asha, booking, "confirm");

		assertThat(result).hasStatusOk();
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("CONFIRMED");
		assertThat(bookingStatus(booking)).isEqualTo("CONFIRMED");
		assertThat(seatStatus()).isEqualTo("BOOKED");
		assertThat(jdbc.queryForObject("SELECT confirmed FROM booking_seats", Boolean.class)).isTrue();
	}

	@Test
	void confirmAfterExpiryIsRejectedEvenIfTheJobHasNotRun() {
		long booking = book(asha, seatId);
		endHold(booking);

		assertThat(post(asha, booking, "confirm")).hasStatus(HttpStatus.CONFLICT);

		assertThat(bookingStatus(booking)).isEqualTo("PENDING");
		assertThat(seatStatus()).isEqualTo("HELD");
	}

	@Test
	void finishedBookingsCannotBeConfirmedOrCancelledAgain() {
		long booking = book(asha, seatId);
		assertThat(post(asha, booking, "cancel")).hasStatusOk();

		assertThat(post(asha, booking, "cancel")).hasStatus(HttpStatus.CONFLICT);
		assertThat(post(asha, booking, "confirm")).hasStatus(HttpStatus.CONFLICT);
	}

	@Test
	void cancellingAPendingBookingFreesTheSeat() {
		long booking = book(asha, seatId);

		assertThat(post(asha, booking, "cancel")).bodyJson().extractingPath("$.status").isEqualTo("CANCELLED");

		assertThat(seatStatus()).isEqualTo("AVAILABLE");
	}

	@Test
	void seatOfACancelledConfirmedBookingCanBeSoldAgain() {
		long first = book(asha, seatId);
		assertThat(post(asha, first, "confirm")).hasStatusOk();
		assertThat(post(asha, first, "cancel")).hasStatusOk();

		assertThat(post(ravi, book(ravi, seatId), "confirm")).hasStatusOk();
		assertThat(seatStatus()).isEqualTo("BOOKED");
	}

	@Test
	void cannotCancelOnceTheEventHasStarted() {
		long booking = book(asha, seatId);
		jdbc.update("UPDATE events SET starts_at = now() - interval '1 minute'");

		assertThat(post(asha, booking, "cancel")).hasStatus(HttpStatus.CONFLICT);
		assertThat(seatStatus()).isEqualTo("HELD");
	}

	@Test
	void onlyTheOwnerCanConfirmOrCancel() {
		long booking = book(asha, seatId);

		assertThat(post(ravi, booking, "confirm")).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(post(ravi, booking, "cancel")).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(mvc.post().uri("/api/v1/bookings/{id}/confirm", booking).exchange())
			.hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(bookingStatus(booking)).isEqualTo("PENDING");
	}

	@Test
	void jobExpiresOnlyOverdueBookings() {
		long overdue = book(asha, seatId);
		long current = book(ravi, insertSeat("A2"));
		endHold(overdue);

		expiryJob.expireOverdueBookings();

		assertThat(bookingStatus(overdue)).isEqualTo("EXPIRED");
		assertThat(seatStatus()).isEqualTo("AVAILABLE");
		assertThat(bookingStatus(current)).isEqualTo("PENDING");
	}

	/** Ravi may claim the seat after Asha's hold ends but before the job reaches her booking. */
	@Test
	void expiringAnOldBookingKeepsTheSeatOfTheNewOne() {
		long old = book(asha, seatId);
		endHold(old);
		long current = book(ravi, seatId);

		expiryJob.expireOverdueBookings();

		assertThat(bookingStatus(old)).isEqualTo("EXPIRED");
		assertThat(seatStatus()).isEqualTo("HELD");
		assertThat(post(ravi, current, "confirm")).hasStatusOk();
	}

	/** A confirm can read the time, get delayed, and continue after the hold has been lost. */
	@Test
	void delayedConfirmCannotTakeASeatThatWasClaimedSince() {
		long old = book(asha, seatId);
		endHold(old);
		var justBeforeExpiry = expiresAt(old).minusMillis(1);
		book(ravi, seatId);

		assertThatThrownBy(() -> bookingService.confirm(asha, old, justBeforeExpiry))
			.isInstanceOf(ResponseStatusException.class);

		assertThat(bookingStatus(old)).isEqualTo("PENDING");
		assertThat(seatStatus()).isEqualTo("HELD");
	}

	/** Each side is given a time at which it is allowed to act, so only the update can decide. */
	@RepeatedTest(10)
	void confirmAndExpiryAtTheSameMomentHaveOneWinner() throws Exception {
		long booking = book(asha, seatId);
		var expiresAt = expiresAt(booking);
		var barrier = new CyclicBarrier(2);

		boolean confirmed;
		try (var executor = Executors.newFixedThreadPool(2)) {
			var confirm = executor.submit(() -> {
				barrier.await();
				try {
					bookingService.confirm(asha, booking, expiresAt.minusMillis(1));
					return true;
				}
				catch (ResponseStatusException ex) {
					return false;
				}
			});
			var expire = executor.submit(() -> {
				barrier.await();
				bookingService.expire(booking, expiresAt);
				return null;
			});
			confirmed = confirm.get();
			expire.get();
		}

		assertThat(bookingStatus(booking)).isEqualTo(confirmed ? "CONFIRMED" : "EXPIRED");
		assertThat(seatStatus()).isEqualTo(confirmed ? "BOOKED" : "AVAILABLE");
	}

	@Test
	void listsOnlyYourOwnBookingsNewestFirst() {
		long first = book(asha, seatId);
		long second = book(asha, insertSeat("A2"));
		book(ravi, insertSeat("A3"));
		endHold(first);

		var result = mvc.get()
			.uri("/api/v1/bookings")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token(asha))
			.exchange();

		assertThat(result).hasStatusOk();
		assertThat(result).bodyJson().extractingPath("$.total_count").isEqualTo(2);
		assertThat(result).bodyJson()
			.extractingPath("$.items[*].id")
			.asArray()
			.containsExactly((int) second, (int) first);
		assertThat(result).bodyJson()
			.extractingPath("$.items[*].status")
			.asArray()
			.containsExactly("PENDING", "EXPIRED");
		assertThat(result).bodyJson().extractingPath("$.items[*].seats[*].label").asArray().containsExactly("A2", "A1");
		assertThat(mvc.get().uri("/api/v1/bookings").exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	private long book(long userId, long seatId) {
		return bookingService.create(userId, eventId, Set.of(seatId)).booking().getId();
	}

	private MvcTestResult post(long userId, long bookingId, String action) {
		return mvc.post()
			.uri("/api/v1/bookings/{id}/{action}", bookingId, action)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token(userId))
			.header("Idempotency-Key", UUID.randomUUID())
			.exchange();
	}

	private String token(long userId) {
		return TestTokens.create(jwtEncoder, userId, "USER", Instant.now().plus(Duration.ofMinutes(1)));
	}

	/** Moves the end of a hold into the past, on the booking and on its seats. */
	private void endHold(long bookingId) {
		jdbc.update("UPDATE bookings SET expires_at = now() - interval '1 second' WHERE id = ?", bookingId);
		jdbc.update("""
				UPDATE seats s SET held_until = b.expires_at FROM booking_seats bs JOIN bookings b ON b.id = bs.booking_id
				WHERE bs.seat_id = s.id AND b.id = ?""", bookingId);
	}

	private Instant expiresAt(long bookingId) {
		return jdbc.queryForObject("SELECT expires_at FROM bookings WHERE id = ?", Timestamp.class, bookingId)
			.toInstant();
	}

	private String bookingStatus(long bookingId) {
		return jdbc.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, bookingId);
	}

	private String seatStatus() {
		return jdbc.queryForObject("SELECT status FROM seats WHERE id = ?", String.class, seatId);
	}

	private long insertSeat(String label) {
		return jdbc.queryForObject("INSERT INTO seats (event_id, label, price_paise) VALUES (?, ?, 50000) RETURNING id",
				Long.class, eventId, label);
	}

	private long insertUser() {
		return jdbc.queryForObject("""
				INSERT INTO users (email, password_hash, role) VALUES (?, 'unused', 'USER')
				RETURNING id""", Long.class, UUID.randomUUID() + "@example.com");
	}

}
