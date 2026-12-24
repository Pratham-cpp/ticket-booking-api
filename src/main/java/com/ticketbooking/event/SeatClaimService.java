package com.ticketbooking.event;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Reserves seats for a booking. */
@Service
public class SeatClaimService {

	private final EventRepository events;

	private final SeatRepository seats;

	SeatClaimService(EventRepository events, SeatRepository seats) {
		this.events = events;
		this.seats = seats;
	}

	public record ClaimedSeat(long id, String label, long pricePaise) {
	}

	/**
	 * Holds every seat until {@code heldUntil}, or throws and holds none. MANDATORY means the
	 * caller must already have a transaction, because without one there is nothing to roll
	 * back.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public List<ClaimedSeat> claim(long eventId, Set<Long> seatIds, Instant now, Instant heldUntil) {
		var event = events.findById(eventId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found"));
		if (!event.getStartsAt().isAfter(now)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Event has already started");
		}
		// Also stops a booking for one event from including another event's seat.
		var requested = seats.findByEventIdAndIdInOrderById(eventId, seatIds);
		if (requested.size() < seatIds.size()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Seat not found in this event");
		}

		holdAll(seatIds, now, heldUntil);

		return requested.stream()
			.map(seat -> new ClaimedSeat(seat.getId(), seat.getLabel(), seat.getPricePaise()))
			.toList();
	}

	/**
	 * Marks every seat as HELD until {@code heldUntil}. A seat can be claimed if it is
	 * AVAILABLE, or if it is HELD but that hold ended before {@code now}. If any seat cannot
	 * be claimed, throws a 409 (CONFLICT), which makes the caller's transaction undo the seats
	 * already held here.
	 */
	private void holdAll(Set<Long> seatIds, Instant now, Instant heldUntil) {
		// Every booking locks its seats in the same order, lowest id first. Otherwise two
		// bookings could each hold a seat the other is waiting for, which is a deadlock.
		for (long seatId : new TreeSet<>(seatIds)) {
			if (seats.hold(seatId, now, heldUntil) == 0) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "A seat is no longer available");
			}
		}
	}

}
