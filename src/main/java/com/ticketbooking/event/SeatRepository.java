package com.ticketbooking.event;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** Reads and creates seats. */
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

}
