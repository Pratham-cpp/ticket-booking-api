package com.ticketbooking.booking;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.ticketbooking.OpenApiConfig;
import com.ticketbooking.booking.BookingService.NewBooking;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * The booking endpoints. The user always comes from the access token, never from the request
 * body, so nobody can book as someone else.
 */
@RestController
@RequestMapping("/api/v1/bookings")
@Tag(name = "Bookings")
@SecurityRequirement(name = OpenApiConfig.BEARER)
class BookingController {

	private final BookingService bookingService;

	BookingController(BookingService bookingService) {
		this.bookingService = bookingService;
	}

	/** A set, so the same seat listed twice counts once. */
	record CreateBookingRequest(@NotNull Long eventId, @NotEmpty @Size(max = 10) Set<@NotNull Long> seatIds) {
	}

	record BookingResponse(long id, long eventId, BookingStatus status, long totalPaise, Instant expiresAt,
			List<BookedSeatResponse> seats) {

		static BookingResponse from(NewBooking created) {
			var booking = created.booking();
			var seats = created.seats()
				.stream()
				.map(seat -> new BookedSeatResponse(seat.id(), seat.label(), seat.pricePaise()))
				.toList();
			return new BookingResponse(booking.getId(), booking.getEventId(), booking.getStatus(),
					booking.getTotalPaise(), booking.getExpiresAt(), seats);
		}

	}

	record BookedSeatResponse(long id, String label, long pricePaise) {
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Hold seats for 5 minutes",
			description = "All or nothing: if any seat is taken, the answer is 409 and no seat is held.")
	BookingResponse create(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody CreateBookingRequest request) {
		long userId = Long.parseLong(jwt.getSubject());
		return BookingResponse.from(bookingService.create(userId, request.eventId(), request.seatIds()));
	}

}
