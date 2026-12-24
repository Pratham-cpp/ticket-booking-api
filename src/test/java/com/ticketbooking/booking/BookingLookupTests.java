package com.ticketbooking.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.ticketbooking.IntegrationTest;
import com.ticketbooking.TestTokens;

/** What the seat map and booking pages read: one event, one booking, and one event's bookings. */
@IntegrationTest
class BookingLookupTests {

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private BookingService bookingService;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JwtEncoder jwtEncoder;

	private long asha;

	private long concert;

	private long booking;

	@BeforeEach
	void createBooking() {
		asha = insertUser();
		concert = insertEvent("Concert");
		booking = book(asha, concert);
	}

	@AfterEach
	void deleteBookingsAndEvents() {
		for (String table : List.of("booking_seats", "bookings", "seats", "events")) {
			jdbc.update("DELETE FROM " + table);
		}
	}

	@Test
	void anyoneCanReadOneEvent() {
		assertThat(mvc.get().uri("/api/v1/events/{id}", concert)).hasStatusOk()
			.bodyJson()
			.extractingPath("$.name")
			.isEqualTo("Concert");
		assertThat(mvc.get().uri("/api/v1/events/999999")).hasStatus(404);
	}

	@Test
	void ownerSeesTheBookingAndTheTimeLeft() {
		var result = get("/" + booking, asha);

		assertThat(result).hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("PENDING");
		assertThat(result).bodyJson()
			.extractingPath("$.expires_in")
			.asInstanceOf(InstanceOfAssertFactories.INTEGER)
			.isBetween(280, 300);
		assertThat(result).bodyJson().extractingPath("$.seats[*].label").asArray().containsExactly("A1");
	}

	@Test
	void timeLeftIsRoundedUpUntilTheHoldEnds() {
		var details = bookingService.find(asha, booking);
		var end = details.booking().getExpiresAt();

		assertThat(BookingController.BookingResponse.from(details, end.minusMillis(1500)).expiresIn()).isEqualTo(2);
		assertThat(BookingController.BookingResponse.from(details, end.minusMillis(1)).expiresIn()).isEqualTo(1);
		assertThat(BookingController.BookingResponse.from(details, end).expiresIn()).isZero();
	}

	@Test
	void finishedBookingHasNoTimeLeft() {
		bookingService.cancel(asha, booking, Instant.now());

		assertThat(get("/" + booking, asha)).bodyJson().extractingPath("$.expires_in").isEqualTo(0);
	}

	@Test
	void someoneElsesBookingLooksLikeItDoesNotExist() {
		assertThat(get("/" + booking, insertUser())).hasStatus(404);
		assertThat(mvc.get().uri("/api/v1/bookings/{id}", booking)).hasStatus(401);
	}

	@Test
	void listCanBeLimitedToOneEvent() {
		long play = insertEvent("Play");
		long other = book(asha, play);
		book(insertUser(), play);

		var result = get("?event_id=" + play, asha);

		assertThat(result).bodyJson().extractingPath("$.items[*].id").asArray().containsExactly((int) other);
		assertThat(get("", asha)).bodyJson().extractingPath("$.total_count").isEqualTo(2);
	}

	private MvcTestResult get(String path, long userId) {
		var token = TestTokens.create(jwtEncoder, userId, "USER", Instant.now().plusSeconds(60));
		return mvc.get().uri("/api/v1/bookings" + path).header(HttpHeaders.AUTHORIZATION, "Bearer " + token).exchange();
	}

	private long book(long userId, long eventId) {
		long seat = jdbc.queryForObject("""
				INSERT INTO seats (event_id, label, price_paise)
				VALUES (?, 'A' || (SELECT count(*) + 1 FROM seats WHERE event_id = ?), 50000) RETURNING id""",
				Long.class, eventId, eventId);
		return bookingService.create(userId, eventId, Set.of(seat)).booking().getId();
	}

	private long insertEvent(String name) {
		return jdbc.queryForObject("""
				INSERT INTO events (name, venue, starts_at, icon_code)
				VALUES (?, 'Main Hall', now() + interval '1 day', 'MUSIC') RETURNING id""", Long.class, name);
	}

	private long insertUser() {
		return jdbc.queryForObject("INSERT INTO users (email, password_hash, role) VALUES (?, 'unused', 'USER') RETURNING id",
				Long.class, UUID.randomUUID() + "@example.com");
	}

}
