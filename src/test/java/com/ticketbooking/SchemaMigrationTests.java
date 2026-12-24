package com.ticketbooking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** Each test's data is rolled back. */
@IntegrationTest
@Transactional
class SchemaMigrationTests {

	@Autowired
	private Flyway flyway;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void appliesEveryMigrationOnStartup() {
		assertThat(flyway.info().applied()).isNotEmpty();
		assertThat(flyway.info().pending()).isEmpty();
	}

	@Test
	void usesUtcForDatabaseSessions() {
		assertThat(jdbc.queryForObject("SHOW TimeZone", String.class)).isEqualTo("UTC");
	}

	@Test
	void createsEveryTable() {
		var tables = jdbc.queryForList(
				"SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'", String.class);

		assertThat(tables).contains("users", "events", "seats", "bookings", "booking_seats", "idempotency_keys",
				"refresh_tokens");
	}

	@Test
	void rejectsDuplicateSeatLabelInOneEvent() {
		long eventId = insertEvent();
		insertSeat(eventId, "A1", "AVAILABLE");

		assertThatThrownBy(() -> insertSeat(eventId, "A1", "AVAILABLE"))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("uq_seats_event_label");
	}

	@Test
	void allowsSameSeatLabelInDifferentEvents() {
		insertSeat(insertEvent(), "A1", "AVAILABLE");
		insertSeat(insertEvent(), "A1", "AVAILABLE");

		assertThat(jdbc.queryForObject("SELECT count(*) FROM seats WHERE label = 'A1'", Long.class)).isEqualTo(2);
	}

	@Test
	void rejectsHeldSeatWithoutExpiry() {
		long eventId = insertEvent();

		assertThatThrownBy(() -> insertSeat(eventId, "A1", "HELD"))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("ck_seats_held_until");
	}

	@Test
	void allowsOnlyOneConfirmedBookingPerSeat() {
		long eventId = insertEvent();
		insertSeat(eventId, "A1", "AVAILABLE");
		long seatId = jdbc.queryForObject("SELECT id FROM seats WHERE event_id = ?", Long.class, eventId);

		insertBookedSeat(eventId, seatId, false);
		insertBookedSeat(eventId, seatId, false);
		insertBookedSeat(eventId, seatId, true);

		assertThatThrownBy(() -> insertBookedSeat(eventId, seatId, true))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("uq_booking_seats_confirmed_seat");
	}

	private void insertBookedSeat(long eventId, long seatId, boolean confirmed) {
		long userId = jdbc.queryForObject("""
				INSERT INTO users (email, password_hash, role)
				VALUES (gen_random_uuid() || '@example.com', 'unused', 'USER')
				RETURNING id
				""", Long.class);
		long bookingId = jdbc.queryForObject("""
				INSERT INTO bookings (user_id, event_id, total_paise, expires_at)
				VALUES (?, ?, 50000, now())
				RETURNING id
				""", Long.class, userId, eventId);
		jdbc.update("INSERT INTO booking_seats (booking_id, seat_id, price_paise, confirmed) VALUES (?, ?, 50000, ?)",
				bookingId, seatId, confirmed);
	}

	private long insertEvent() {
		return jdbc.queryForObject("""
				INSERT INTO events (name, venue, starts_at, icon_code)
				VALUES ('Concert', 'Main Hall', now() + interval '1 day', 'MUSIC')
				RETURNING id
				""", Long.class);
	}

	private void insertSeat(long eventId, String label, String status) {
		jdbc.update("INSERT INTO seats (event_id, label, price_paise, status) VALUES (?, ?, 50000, ?)", eventId, label,
				status);
	}

}
