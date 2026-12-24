package com.ticketbooking.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.web.server.ResponseStatusException;

import com.ticketbooking.IntegrationTest;
import com.ticketbooking.TestTokens;

/** Proves that seats stay correct when many people book at the same moment. */
@IntegrationTest
class SeatConcurrencyTests {

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private BookingService bookingService;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JwtEncoder jwtEncoder;

	private long userId;

	private long eventId;

	@BeforeEach
	void createUserAndEvent() {
		userId = jdbc.queryForObject("""
				INSERT INTO users (email, password_hash, role) VALUES (?, 'unused', 'USER')
				RETURNING id""", Long.class, UUID.randomUUID() + "@example.com");
		eventId = jdbc.queryForObject("""
				INSERT INTO events (name, venue, starts_at, icon_code)
				VALUES ('Concert', 'Main Hall', now() + interval '1 day', 'MUSIC')
				RETURNING id""", Long.class);
	}

	@AfterEach
	void deleteBookingsAndEvents() {
		for (String table : List.of("booking_seats", "bookings", "seats", "events")) {
			jdbc.update("DELETE FROM " + table);
		}
	}

	@Test
	void oneHundredRequestsForOneSeatGiveOneSuccess() throws Exception {
		long seatId = insertSeats(1).getFirst();
		String token = TestTokens.create(jwtEncoder, userId, "USER", Instant.now().plusSeconds(60));
		Callable<Integer> request = () -> mvc.post()
			.uri("/api/v1/bookings")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
					{"event_id": %d, "seat_ids": [%d]}""".formatted(eventId, seatId))
			.exchange()
			.getResponse()
			.getStatus();

		var statuses = runTogether(Collections.nCopies(100, request));

		assertThat(statuses).filteredOn(status -> status == 201).hasSize(1);
		assertThat(statuses).filteredOn(status -> status == 409).hasSize(99);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM bookings", Long.class)).isEqualTo(1);
	}

	/**
	 * Half the requests list the seats backwards. If seats were locked in the order given, two
	 * requests could each hold a seat the other needs, and PostgreSQL would stop one with a
	 * deadlock error (500) instead of a clean 409. Calls the service directly, because the
	 * JSON parser does not keep the order of the seat ids.
	 */
	@RepeatedTest(5)
	void overlappingRequestsInOppositeOrdersNeverDeadlock() throws Exception {
		var seatIds = insertSeats(10);
		var requests = new ArrayList<Callable<Integer>>();
		for (int i = 0; i < 10; i++) {
			requests.add(() -> book(seatIds));
			requests.add(() -> book(seatIds.reversed()));
		}

		var statuses = runTogether(requests);

		assertThat(statuses).filteredOn(status -> status == 201).hasSize(1);
		assertThat(statuses).filteredOn(status -> status == 409).hasSize(19);
	}

	/** Lets any other code that loaded the seat earlier notice that it has changed since. */
	@Test
	void holdingASeatIncreasesItsVersion() {
		var seatIds = insertSeats(1);

		assertThat(book(seatIds)).isEqualTo(201);

		assertThat(jdbc.queryForObject("SELECT version FROM seats", Long.class)).isEqualTo(1);
	}

	/** Returns the status the API would send. An unexpected failure counts as 500. */
	private int book(List<Long> seatIds) {
		try {
			bookingService.create(userId, eventId, new LinkedHashSet<>(seatIds));
			return 201;
		}
		catch (ResponseStatusException ex) {
			return ex.getStatusCode().value();
		}
		catch (RuntimeException ex) {
			return 500;
		}
	}

	/** Starts every call at the same moment, each on its own thread. */
	private static <T> List<T> runTogether(List<Callable<T>> calls) throws Exception {
		var barrier = new CyclicBarrier(calls.size());
		try (var executor = Executors.newFixedThreadPool(calls.size())) {
			var futures = calls.stream().map(call -> executor.submit(() -> {
				barrier.await();
				return call.call();
			})).toList();
			var results = new ArrayList<T>();
			for (var future : futures) {
				results.add(future.get());
			}
			return results;
		}
	}

	private List<Long> insertSeats(int count) {
		return jdbc.queryForList("""
				INSERT INTO seats (event_id, label, price_paise)
				SELECT ?, 'A' || n, 50000 FROM generate_series(1, ?) AS n
				RETURNING id""", Long.class, eventId, count);
	}

}
