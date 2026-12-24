package com.ticketbooking.event;

import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.ticketbooking.PageResponse;

/** Creates events with their seats, and finds events and seats. */
@Service
class EventService {

	private final EventRepository events;

	private final SeatRepository seats;

	EventService(EventRepository events, SeatRepository seats) {
		this.events = events;
		this.seats = seats;
	}

	/** A row to create: label A with seatCount 3 becomes seats A1, A2 and A3. */
	record SeatRow(String label, int seatCount, long pricePaise) {
	}

	/** One transaction: the event and all its seats are saved, or nothing is. */
	@Transactional
	Event create(Event event, List<SeatRow> rows) {
		if (rows.stream().map(SeatRow::label).distinct().count() < rows.size()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Row labels must be different");
		}
		var saved = events.saveAndFlush(event);
		rows.forEach(row -> seats.createRow(saved.getId(), row.label(), row.seatCount(), row.pricePaise()));
		return saved;
	}

	/** Finds events that have not started, soonest first. */
	Page<Event> findUpcoming(int page, int size) {
		return events.findByStartsAtAfter(Instant.now(), soonestFirst(page, size));
	}

	/** Finds events that this admin created and that have not started, soonest first. */
	Page<Event> findHostedBy(long userId, int page, int size) {
		return events.findByCreatedByAndStartsAtAfter(userId, Instant.now(), soonestFirst(page, size));
	}

	/** Finds events that this user has booked and that have not started, soonest first. */
	Page<Event> findBookedBy(long userId, int page, int size) {
		return events.findBookedBy(userId, Instant.now(), soonestFirst(page, size));
	}

	private static PageRequest soonestFirst(int page, int size) {
		// The id breaks ties, so events with the same start time never swap pages.
		return PageRequest.of(page, Math.min(size, PageResponse.MAX_SIZE), Sort.by("startsAt", "id"));
	}

	Event find(long eventId) {
		return events.findById(eventId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found"));
	}

	/** Fails with 404 for an unknown event, so it is not mistaken for one without seats. */
	List<Seat> findSeats(long eventId) {
		if (!events.existsById(eventId)) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found");
		}
		return seats.findByEventIdOrderById(eventId);
	}

}
