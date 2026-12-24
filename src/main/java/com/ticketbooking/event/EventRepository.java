package com.ticketbooking.event;

import java.time.Instant;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/** Reads and saves events. */
interface EventRepository extends JpaRepository<Event, Long> {

	/** Returns one page of later events, and runs a second query for the total count. */
	Page<Event> findByStartsAtAfter(Instant time, Pageable pageable);

}
