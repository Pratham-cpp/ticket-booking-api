package com.ticketbooking.booking;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.ticketbooking.PageResponse;
import com.ticketbooking.event.SeatClaimService;
import com.ticketbooking.event.SeatClaimService.SeatInfo;
import com.ticketbooking.payment.MockPaymentService;

/**
 * Creates bookings and moves them from PENDING to CONFIRMED, CANCELLED or EXPIRED. Every move
 * changes the booking row first and its seats second, in one transaction. The booking row
 * decides who wins a race.
 */
@Service
class BookingService {

	static final Duration HOLD_DURATION = Duration.ofMinutes(5);

	private final BookingRepository bookings;

	private final SeatClaimService seatClaims;

	private final MockPaymentService payments;

	BookingService(BookingRepository bookings, SeatClaimService seatClaims, MockPaymentService payments) {
		this.bookings = bookings;
		this.seatClaims = seatClaims;
		this.payments = payments;
	}

	record BookingDetails(Booking booking, List<SeatInfo> seats) {
	}

	/**
	 * Holds the seats and saves the booking in one transaction. If claiming any seat throws,
	 * everything is rolled back, including seats already claimed by this call.
	 */
	@Transactional
	BookingDetails create(long userId, long eventId, Set<Long> seatIds) {
		var now = Instant.now();
		var expiresAt = now.plus(HOLD_DURATION);
		var claimed = seatClaims.claim(eventId, seatIds, now, expiresAt);
		var bookedSeats = claimed.stream()
			.map(seat -> new BookedSeat(seat.id(), seat.pricePaise()))
			.collect(Collectors.toSet());
		return new BookingDetails(bookings.save(new Booking(userId, eventId, bookedSeats, now, expiresAt)), claimed);
	}

	/**
	 * Takes the mock payment and makes the seats permanent. Checks the expiry itself, so it is
	 * correct even if the expiry job has not run yet.
	 */
	@Transactional
	BookingDetails confirm(long userId, long bookingId, Instant now) {
		var booking = findOwn(userId, bookingId);
		var seatIds = booking.getSeatIds();
		if (bookings.confirm(bookingId, now) == 0) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Booking has expired or is already finished");
		}
		seatClaims.book(seatIds, booking.getExpiresAt());
		bookings.setSeatsConfirmed(bookingId, true);
		payments.charge(bookingId, booking.getTotalPaise());
		return reload(bookingId);
	}

	/** Frees the seats of a pending or confirmed booking, as long as the event has not started. */
	@Transactional
	BookingDetails cancel(long userId, long bookingId, Instant now) {
		var booking = findOwn(userId, bookingId);
		var seatIds = booking.getSeatIds();
		if (seatClaims.hasStarted(booking.getEventId(), now)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Event has already started");
		}
		if (bookings.cancel(bookingId) == 0) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Booking is already finished");
		}
		bookings.setSeatsConfirmed(bookingId, false);
		seatClaims.release(seatIds, booking.getExpiresAt());
		return reload(bookingId);
	}

	/** Expires one overdue booking. Does nothing if someone confirmed or cancelled it first. */
	@Transactional
	void expire(long bookingId, Instant now) {
		var booking = bookings.findById(bookingId).orElseThrow();
		var seatIds = booking.getSeatIds();
		if (bookings.expire(bookingId, now) == 1) {
			seatClaims.release(seatIds, booking.getExpiresAt());
		}
	}

	@Transactional(readOnly = true)
	BookingDetails find(long userId, long bookingId) {
		findOwn(userId, bookingId);
		return reload(bookingId);
	}

	/**
	 * One page of this user's bookings, newest first. Loads the seats of all of them in one go.
	 * @param eventId only bookings for this event, or null for all of them
	 */
	@Transactional(readOnly = true)
	Page<BookingDetails> findOwn(long userId, Long eventId, int page, int size) {
		var sort = Sort.by("createdAt", "id").descending();
		var pageable = PageRequest.of(page, Math.min(size, PageResponse.MAX_SIZE), sort);
		var found = eventId == null ? bookings.findByUserId(userId, pageable)
				: bookings.findByUserIdAndEventId(userId, eventId, pageable);
		var seatIds = found.stream().flatMap(booking -> booking.getSeatIds().stream()).collect(Collectors.toSet());
		var seatsById = seatClaims.find(seatIds)
			.stream()
			.collect(Collectors.toMap(SeatInfo::id, Function.identity()));
		return found.map(booking -> new BookingDetails(booking,
				booking.getSeatIds().stream().sorted().map(seatsById::get).toList()));
	}

	/** Answers 404 for someone else's booking, so nobody can find out which ids exist. */
	private Booking findOwn(long userId, long bookingId) {
		return bookings.findById(bookingId)
			.filter(booking -> booking.getUserId() == userId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Booking not found"));
	}

	/** An update query does not change objects already in memory, so the new status is read again. */
	private BookingDetails reload(long bookingId) {
		var booking = bookings.findById(bookingId).orElseThrow();
		return new BookingDetails(booking, seatClaims.find(booking.getSeatIds()));
	}

}
