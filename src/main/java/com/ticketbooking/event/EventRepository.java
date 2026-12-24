package com.ticketbooking.event;

import java.time.Instant;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

/** Reads and saves events. */
@Transactional(readOnly = true)
interface EventRepository extends JpaRepository<Event, Long> {

	/** Returns one page of later events, and runs a second query for the total count. */
	Page<Event> findByStartsAtAfter(Instant time, Pageable pageable);

	Page<Event> findByCreatedByAndStartsAtAfter(long userId, Instant time, Pageable pageable);

	/**
	 * Finds later events that this user has a place at: a confirmed booking, or a hold that is
	 * still running. Each event appears once, however many bookings the user has for it.
	 */
	@Query("""
			SELECT e FROM Event e WHERE e.startsAt > :now AND EXISTS (
				SELECT 1 FROM Booking b WHERE b.eventId = e.id AND b.userId = :userId
				AND (b.status = CONFIRMED OR (b.status = PENDING AND b.expiresAt > :now)))""")
	Page<Event> findBookedBy(long userId, Instant now, Pageable pageable);

}
