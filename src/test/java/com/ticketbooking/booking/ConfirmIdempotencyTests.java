package com.ticketbooking.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntFunction;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import com.ticketbooking.IntegrationTest;
import com.ticketbooking.TestTokens;

/** Paying twice for one booking must confirm it once and give the same answer both times. */
@IntegrationTest
class ConfirmIdempotencyTests {

	private static final int THREADS = 20;

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private BookingService bookingService;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JwtEncoder jwtEncoder;

	private final String key = UUID.randomUUID().toString();

	private long asha;

	private long eventId;

	private long booking;

	private record Answer(int status, String body) {
	}

	@BeforeEach
	void createBooking() {
		asha = insertUser();
		eventId = jdbc.queryForObject("""
				INSERT INTO events (name, venue, starts_at, icon_code)
				VALUES ('Concert', 'Main Hall', now() + interval '1 day', 'MUSIC')
				RETURNING id""", Long.class);
		booking = book(asha, "A1");
	}

	@AfterEach
	void deleteBookingsAndEvents() {
		for (String table : List.of("idempotency_keys", "booking_seats", "bookings", "seats", "events")) {
			jdbc.update("DELETE FROM " + table);
		}
	}

	@Test
	void repeatGetsTheFirstAnswerAgain() {
		var first = confirm(asha, booking, key);
		var second = confirm(asha, booking, key);

		assertThat(first.status()).isEqualTo(200);
		assertThat(first.body()).contains("CONFIRMED");
		assertThat(second).isEqualTo(first);
	}

	/** A repeat answers "what happened to my request?", not "what is the booking like now?". */
	@Test
	void repeatGetsTheFirstAnswerEvenAfterACancel() {
		var first = confirm(asha, booking, key);
		bookingService.cancel(asha, booking, Instant.now());

		assertThat(confirm(asha, booking, key)).isEqualTo(first);
	}

	@Test
	void sameKeyForAnotherBookingIsRefused() {
		long other = book(asha, "A2");
		confirm(asha, booking, key);

		assertThat(confirm(asha, other, key).status()).isEqualTo(409);
		assertThat(statusOf(other)).isEqualTo("PENDING");
	}

	@Test
	void newKeyDoesNotConfirmAgain() {
		confirm(asha, booking, key);

		assertThat(confirm(asha, booking, "another-key").status()).isEqualTo(409);
	}

	@Test
	void twoUsersMayUseTheSameKey() {
		long ravi = insertUser();
		long ravisBooking = book(ravi, "A2");

		assertThat(confirm(asha, booking, key).status()).isEqualTo(200);
		assertThat(confirm(ravi, ravisBooking, key).status()).isEqualTo(200);
	}

	@Test
	void failedRequestDoesNotUseUpTheKey() {
		assertThat(confirm(asha, 999999, key).status()).isEqualTo(404);

		assertThat(jdbc.queryForObject("SELECT count(*) FROM idempotency_keys", Long.class)).isZero();
		assertThat(confirm(asha, booking, key).status()).isEqualTo(200);
	}

	@Test
	void keyIsRequired() {
		assertThat(confirm(asha, booking, null).status()).isEqualTo(400);
		assertThat(confirm(asha, booking, " ").status()).isEqualTo(400);
		assertThat(confirm(asha, booking, "x".repeat(101)).status()).isEqualTo(400);
		assertThat(statusOf(booking)).isEqualTo("PENDING");
	}

	@RepeatedTest(5)
	void simultaneousRetriesConfirmOnceAndAllGetTheSameAnswer() throws Exception {
		var answers = runTogether(i -> confirm(asha, booking, key));

		assertThat(answers).hasSize(THREADS).allMatch(answer -> answer.status() == 200);
		assertThat(answers).map(Answer::body).containsOnly(answers.getFirst().body());
		// Raised once by the hold and once by a single confirmation.
		assertThat(jdbc.queryForObject("SELECT version FROM seats", Long.class)).isEqualTo(2);
	}

	@Test
	void simultaneousRequestsWithDifferentKeysConfirmOnce() throws Exception {
		var answers = runTogether(i -> confirm(asha, booking, key + i));

		assertThat(answers).filteredOn(answer -> answer.status() == 200).hasSize(1);
		assertThat(answers).filteredOn(answer -> answer.status() == 409).hasSize(THREADS - 1);
	}

	private Answer confirm(long userId, long bookingId, String key) {
		var token = TestTokens.create(jwtEncoder, userId, "USER", Instant.now().plusSeconds(60));
		var request = mvc.post()
			.uri("/api/v1/bookings/{id}/confirm", bookingId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		if (key != null) {
			request.header("Idempotency-Key", key);
		}
		var response = request.exchange().getResponse();
		return new Answer(response.getStatus(), new String(response.getContentAsByteArray()));
	}

	/** Starts every call at the same moment, each on its own thread. */
	private static List<Answer> runTogether(IntFunction<Answer> call) throws Exception {
		var barrier = new CyclicBarrier(THREADS);
		try (var executor = Executors.newFixedThreadPool(THREADS)) {
			var futures = new ArrayList<Future<Answer>>();
			for (int i = 0; i < THREADS; i++) {
				int number = i;
				futures.add(executor.submit(() -> {
					barrier.await();
					return call.apply(number);
				}));
			}
			var answers = new ArrayList<Answer>();
			for (var future : futures) {
				answers.add(future.get());
			}
			return answers;
		}
	}

	private long book(long userId, String label) {
		long seatId = jdbc.queryForObject(
				"INSERT INTO seats (event_id, label, price_paise) VALUES (?, ?, 50000) RETURNING id", Long.class,
				eventId, label);
		return bookingService.create(userId, eventId, Set.of(seatId)).booking().getId();
	}

	private String statusOf(long bookingId) {
		return jdbc.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, bookingId);
	}

	private long insertUser() {
		return jdbc.queryForObject("""
				INSERT INTO users (email, password_hash, role) VALUES (?, 'unused', 'USER')
				RETURNING id""", Long.class, UUID.randomUUID() + "@example.com");
	}

}
