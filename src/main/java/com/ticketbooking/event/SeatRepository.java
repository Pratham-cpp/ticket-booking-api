package com.ticketbooking.event;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

/** Reads and creates seats, and changes their status. */
@Transactional(readOnly = true)
interface SeatRepository extends JpaRepository<Seat, Long> {

	List<Seat> findByEventIdOrderById(long eventId);

	/** Returns fewer seats than asked for if some are unknown or belong to another event. */
	List<Seat> findByEventIdAndIdInOrderById(long eventId, Collection<Long> ids);

	List<Seat> findByIdInOrderById(Collection<Long> ids);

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

	/**
	 * Makes a hold permanent. {@code heldUntil} identifies the hold: if someone else has
	 * claimed the seat since, their end time is different and nothing changes. It is kept on
	 * the booked seat, so that {@link #release} can recognise it later.
	 * @return 1 if the seat is now booked, 0 if the hold was lost
	 */
	@Modifying
	@Query("""
			UPDATE Seat s SET s.status = BOOKED, s.version = s.version + 1
			WHERE s.id = :seatId AND s.status = HELD AND s.heldUntil = :heldUntil
			""")
	int book(long seatId, Instant heldUntil);

	/** Frees a held or booked seat, unless someone else has claimed it since. */
	@Modifying
	@Query("""
			UPDATE Seat s SET s.status = AVAILABLE, s.heldUntil = NULL, s.version = s.version + 1
			WHERE s.id = :seatId AND s.heldUntil = :heldUntil
			""")
	void release(long seatId, Instant heldUntil);

}
