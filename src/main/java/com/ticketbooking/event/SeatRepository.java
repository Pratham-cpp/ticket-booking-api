package com.ticketbooking.event;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** Reads, creates and holds seats. */
interface SeatRepository extends JpaRepository<Seat, Long> {

	List<Seat> findByEventIdOrderById(long eventId);

	/** Returns fewer seats than asked for if some are unknown or belong to another event. */
	List<Seat> findByEventIdAndIdInOrderById(long eventId, Collection<Long> ids);

	/** Adds seats A1, A2, A3 and so on in one statement, instead of one insert per seat. */
	@Modifying
	@Query(nativeQuery = true, value = """
			INSERT INTO seats (event_id, label, price_paise)
			SELECT :eventId, :rowLabel || seat_number, :pricePaise
			FROM generate_series(1, :seatCount) AS seat_number
			ORDER BY seat_number
			""")
	void createRow(long eventId, String rowLabel, int seatCount, long pricePaise);

	/**
	 * Holds one seat if it is free, or if its previous hold has ended. Checking and changing
	 * in one statement leaves no gap for another request to take the seat in between.
	 * <p>
	 * An update query skips the automatic {@code @Version} handling, so it raises the version
	 * itself. Code that loaded the seat earlier then cannot save its old copy over this hold.
	 * @return 1 if the seat is now held, 0 if someone else has it
	 */
	@Modifying
	@Query("""
			UPDATE Seat s SET s.status = HELD, s.heldUntil = :heldUntil, s.version = s.version + 1
			WHERE s.id = :seatId
			AND (s.status = AVAILABLE OR (s.status = HELD AND s.heldUntil < :now))
			""")
	int hold(long seatId, Instant now, Instant heldUntil);

}
