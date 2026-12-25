package com.ticketbooking.booking;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.ticketbooking.OpenApiConfig;
import com.ticketbooking.PageResponse;
import com.ticketbooking.booking.BookingService.BookingDetails;
import com.ticketbooking.idempotency.IdempotencyService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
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

	private final IdempotencyService idempotency;

	BookingController(BookingService bookingService, IdempotencyService idempotency) {
		this.bookingService = bookingService;
		this.idempotency = idempotency;
	}

	/** A set, so the same seat listed twice counts once. */
	record CreateBookingRequest(@Schema(example = "7") @NotNull Long eventId,
			@Schema(example = "[301, 302]") @NotEmpty @Size(max = 10) Set<@NotNull Long> seatIds) {
	}

	/**
	 * @param expiresIn seconds left to pay, or 0 if there is nothing to pay for. Rounded up, so that a
	 * countdown never ends while the seats are still held. Clients count down
	 * from this, because their own clock may be wrong. Not a primitive, so that saved responses
	 * from before this field existed can still be read.
	 */
	record BookingResponse(@Schema(example = "1024") long id, @Schema(example = "7") long eventId,
			@Schema(example = "PENDING") BookingStatus status, @Schema(example = "149900") long totalPaise,
			@Schema(example = "2027-03-01T10:05:00Z") Instant expiresAt, @Schema(example = "300") Long expiresIn,
			List<BookedSeatResponse> seats) {

		static BookingResponse from(BookingDetails details, Instant now) {
			var booking = details.booking();
			var seats = details.seats()
				.stream()
				.map(seat -> new BookedSeatResponse(seat.id(), seat.label(), seat.pricePaise()))
				.toList();
			var status = booking.getStatusAt(now);
			long expiresIn = status == BookingStatus.PENDING
					? Duration.between(now, booking.getExpiresAt()).plusNanos(999_999_999).toSeconds() : 0;
			return new BookingResponse(booking.getId(), booking.getEventId(), status, booking.getTotalPaise(),
					booking.getExpiresAt(), expiresIn, seats);
		}

	}

	record BookedSeatResponse(@Schema(example = "301") long id, @Schema(example = "A1") String label,
			@Schema(example = "149900") long pricePaise) {
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Hold seats for 5 minutes",
			description = "All or nothing: if any seat is taken, the answer is 409 and no seat is held.")
	@ApiResponse(responseCode = "404", description = "Seat not found in this event")
	@ApiResponse(responseCode = "409", description = "A seat is no longer available")
	BookingResponse create(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody CreateBookingRequest request) {
		var created = bookingService.create(userId(jwt), request.eventId(), request.seatIds());
		return BookingResponse.from(created, Instant.now());
	}

	@PostMapping("/{id}/confirm")
	@Operation(summary = "Pay for a held booking (mock payment)",
			description = "Send a new random Idempotency-Key for each payment, and the same one when retrying it. "
					+ "A retry gets the first answer again. Answers 409 if the hold has ended, the booking is "
					+ "already finished, or the key was used for another booking.")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "Booking not found")
	@ApiResponse(responseCode = "409", description = "Booking has expired or is already finished")
	BookingResponse confirm(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt, @Parameter(example = "1024") @PathVariable long id,
			@Parameter(example = "0b9f8a52-6d0e-4c1f-9c3e-2f1f6f0a7a11") @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 100) String idempotencyKey) {
		long userId = userId(jwt);
		return idempotency.runOnce(userId, idempotencyKey, "confirm booking " + id, BookingResponse.class, () -> {
			// Read inside, because a retry may first have waited for the original request.
			var now = Instant.now();
			return BookingResponse.from(bookingService.confirm(userId, id, now), now);
		});
	}

	@PostMapping("/{id}/cancel")
	@Operation(summary = "Cancel a pending or confirmed booking and free its seats",
			description = "Answers 409 if the event has started or the booking is already finished.")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "Booking not found")
	@ApiResponse(responseCode = "409", description = "Event has already started")
	BookingResponse cancel(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt, @Parameter(example = "1024") @PathVariable long id) {
		var now = Instant.now();
		return BookingResponse.from(bookingService.cancel(userId(jwt), id, now), now);
	}

	@GetMapping("/{id}")
	@Operation(summary = "Get one of your own bookings")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "Booking not found")
	BookingResponse get(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt, @Parameter(example = "1024") @PathVariable long id) {
		return BookingResponse.from(bookingService.find(userId(jwt), id), Instant.now());
	}

	@GetMapping
	@Operation(summary = "List your own bookings, newest first",
			description = "Add event_id to see only one event. A size above 50 is treated as 50.")
	PageResponse<BookingResponse> list(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
			@Parameter(example = "7") @RequestParam(name = "event_id", required = false) Long eventId,
			@RequestParam(defaultValue = "0") @Min(0) @Max(1_000_000) int page,
			@RequestParam(defaultValue = "20") @Min(1) int size) {
		var now = Instant.now();
		var result = bookingService.findOwn(userId(jwt), eventId, page, size);
		return new PageResponse<>(result.map(details -> BookingResponse.from(details, now)).getContent(),
				result.getNumber(), result.getSize(), result.getTotalElements());
	}

	private static long userId(Jwt jwt) {
		return Long.parseLong(jwt.getSubject());
	}

}
