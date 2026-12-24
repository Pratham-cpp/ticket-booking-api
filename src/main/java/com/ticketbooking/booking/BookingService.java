package com.ticketbooking.booking;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ticketbooking.event.SeatClaimService;
import com.ticketbooking.event.SeatClaimService.ClaimedSeat;

/** Creates bookings. */
@Service
class BookingService {

	static final Duration HOLD_DURATION = Duration.ofMinutes(5);

	private final BookingRepository bookings;

	private final SeatClaimService seatClaims;

	BookingService(BookingRepository bookings, SeatClaimService seatClaims) {
		this.bookings = bookings;
		this.seatClaims = seatClaims;
	}

	record NewBooking(Booking booking, List<ClaimedSeat> seats) {
	}

	/**
	 * Holds the seats and saves the booking in one transaction. If claiming any seat throws,
	 * everything is rolled back, including seats already claimed by this call.
	 */
	@Transactional
	NewBooking create(long userId, long eventId, Set<Long> seatIds) {
		var now = Instant.now();
		var expiresAt = now.plus(HOLD_DURATION);
		var claimed = seatClaims.claim(eventId, seatIds, now, expiresAt);
		var bookedSeats = claimed.stream()
			.map(seat -> new BookedSeat(seat.id(), seat.pricePaise()))
			.collect(Collectors.toSet());
		return new NewBooking(bookings.save(new Booking(userId, eventId, bookedSeats, now, expiresAt)), claimed);
	}

}
