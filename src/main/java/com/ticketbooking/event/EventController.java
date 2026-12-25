package com.ticketbooking.event;

import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.Page;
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
import com.ticketbooking.event.EventService.SeatRow;
import com.ticketbooking.idempotency.IdempotencyService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/**
 * The event and seat endpoints. Checks the shape of each request and leaves the rest to
 * {@link EventService}.
 */
@RestController
@RequestMapping("/api/v1/events")
@Tag(name = "Events")
class EventController {

	private final EventService eventService;

	private final IdempotencyService idempotency;

	EventController(EventService eventService, IdempotencyService idempotency) {
		this.eventService = eventService;
		this.idempotency = idempotency;
	}

	record CreateEventRequest(@Schema(example = "Sunburn Arena") @NotBlank @Size(max = 200) String name,
			@Schema(example = "NSCI Dome, Mumbai") @NotBlank @Size(max = 200) String venue,
			@Schema(example = "2027-03-14T13:30:00Z") @NotNull @Future Instant startsAt,
			@Schema(example = "MUSIC") @NotNull EventIcon iconCode,
			@NotEmpty @Size(max = 50) List<@NotNull @Valid SeatRowRequest> rows) {
	}

	/** Letters only, so row "A" seat 11 can never clash with a row called "A1". */
	record SeatRowRequest(
			@Schema(example = "A") @NotNull @Pattern(regexp = "[A-Z]{1,3}",
					message = "must be 1 to 3 capital letters") String label,
			@Schema(example = "10") @Min(1) @Max(100) int seatCount,
			@Schema(example = "149900", description = "100 paise are 1 rupee") @PositiveOrZero long pricePaise) {
	}

	record EventResponse(@Schema(example = "7") long id, @Schema(example = "Sunburn Arena") String name,
			@Schema(example = "MUSIC") EventIcon iconCode, @Schema(example = "NSCI Dome, Mumbai") String venue,
			@Schema(example = "2027-03-14T13:30:00Z") Instant startsAt) {

		static EventResponse from(Event event) {
			return new EventResponse(event.getId(), event.getName(), event.getIconCode(), event.getVenue(),
					event.getStartsAt());
		}

	}

	record SeatResponse(@Schema(example = "301") long id, @Schema(example = "A1") String label,
			@Schema(example = "149900") long pricePaise, @Schema(example = "AVAILABLE") SeatStatus status) {
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Create an event and its seats (admin only)",
			description = "A row with label A and seat_count 3 creates seats A1, A2 and A3. Send a new random "
					+ "Idempotency-Key for each event, and the same one when retrying, so that a retry never "
					+ "creates a second event.")
	@SecurityRequirement(name = OpenApiConfig.BEARER)
	@ApiResponse(responseCode = "403", description = "Your account is not allowed to do this.")
	@ApiResponse(responseCode = "409", description = "This key was used for another request")
	EventResponse create(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
			@Parameter(example = "0b9f8a52-6d0e-4c1f-9c3e-2f1f6f0a7a11") @RequestHeader(name = "Idempotency-Key",
					required = false) @Size(min = 1, max = 100) String idempotencyKey,
			@Valid @RequestBody CreateEventRequest request) {
		if (idempotencyKey == null) {
			return create(userId(jwt), request);
		}
		return idempotency.runOnce(userId(jwt), idempotencyKey, "create event " + request, EventResponse.class,
				() -> create(userId(jwt), request));
	}

	private EventResponse create(long userId, CreateEventRequest request) {
		var event = new Event(request.name(), request.venue(), request.startsAt(), request.iconCode(),
				userId);
		var rows = request.rows()
			.stream()
			.map(row -> new SeatRow(row.label(), row.seatCount(), row.pricePaise()))
			.toList();
		return EventResponse.from(eventService.create(event, rows));
	}

	@GetMapping
	@Operation(summary = "List upcoming events, soonest first", description = "A size above 50 is treated as 50.")
	PageResponse<EventResponse> list(@RequestParam(defaultValue = "0") @Min(0) @Max(1_000_000) int page,
			@RequestParam(defaultValue = "20") @Min(1) int size) {
		return toResponse(eventService.findUpcoming(page, size));
	}

	@GetMapping("/hosted")
	@Operation(summary = "List the upcoming events you created, soonest first (admin only)",
			description = "A size above 50 is treated as 50.")
	@SecurityRequirement(name = OpenApiConfig.BEARER)
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "403", description = "Your account is not allowed to do this.")
	PageResponse<EventResponse> hosted(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
			@RequestParam(defaultValue = "0") @Min(0) @Max(1_000_000) int page,
			@RequestParam(defaultValue = "20") @Min(1) int size) {
		return toResponse(eventService.findHostedBy(userId(jwt), page, size));
	}

	@GetMapping("/booked")
	@Operation(summary = "List the upcoming events you have booked, soonest first",
			description = "Includes events whose seats you are holding. A size above 50 is treated as 50.")
	@SecurityRequirement(name = OpenApiConfig.BEARER)
	PageResponse<EventResponse> booked(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
			@RequestParam(defaultValue = "0") @Min(0) @Max(1_000_000) int page,
			@RequestParam(defaultValue = "20") @Min(1) int size) {
		return toResponse(eventService.findBookedBy(userId(jwt), page, size));
	}

	@GetMapping("/{id}")
	@Operation(summary = "Get one event")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "Event not found")
	EventResponse get(@Parameter(example = "7") @PathVariable long id) {
		return EventResponse.from(eventService.find(id));
	}

	@GetMapping("/{id}/seats")
	@Operation(summary = "List every seat of an event")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "Event not found")
	List<SeatResponse> seats(@Parameter(example = "7") @PathVariable long id) {
		var now = Instant.now();
		return eventService.findSeats(id)
			.stream()
			.map(seat -> new SeatResponse(seat.getId(), seat.getLabel(), seat.getPricePaise(), seat.getStatusAt(now)))
			.toList();
	}

	private static PageResponse<EventResponse> toResponse(Page<Event> page) {
		return new PageResponse<>(page.map(EventResponse::from).getContent(), page.getNumber(), page.getSize(),
				page.getTotalElements());
	}

	private static long userId(Jwt jwt) {
		return Long.parseLong(jwt.getSubject());
	}

}
