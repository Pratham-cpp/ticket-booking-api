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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.ticketbooking.OpenApiConfig;
import com.ticketbooking.PageResponse;
import com.ticketbooking.event.EventService.SeatRow;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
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

	EventController(EventService eventService) {
		this.eventService = eventService;
	}

	record CreateEventRequest(@NotBlank @Size(max = 200) String name, @NotBlank @Size(max = 200) String venue,
			@NotNull @Future Instant startsAt, @NotNull EventIcon iconCode,
			@NotEmpty @Size(max = 50) List<@NotNull @Valid SeatRowRequest> rows) {
	}

	/** Letters only, so row "A" seat 11 can never clash with a row called "A1". */
	record SeatRowRequest(@NotNull @Pattern(regexp = "[A-Z]{1,3}") String label, @Min(1) @Max(100) int seatCount,
			@PositiveOrZero long pricePaise) {
	}

	record EventResponse(long id, String name, EventIcon iconCode, String venue, Instant startsAt) {

		static EventResponse from(Event event) {
			return new EventResponse(event.getId(), event.getName(), event.getIconCode(), event.getVenue(),
					event.getStartsAt());
		}

	}

	record SeatResponse(long id, String label, long pricePaise, SeatStatus status) {
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Create an event and its seats (admin only)",
			description = "A row with label A and seat_count 3 creates seats A1, A2 and A3.")
	@SecurityRequirement(name = OpenApiConfig.BEARER)
	EventResponse create(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody CreateEventRequest request) {
		var event = new Event(request.name(), request.venue(), request.startsAt(), request.iconCode(),
				userId(jwt));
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
	EventResponse get(@PathVariable long id) {
		return EventResponse.from(eventService.find(id));
	}

	@GetMapping("/{id}/seats")
	@Operation(summary = "List every seat of an event")
	List<SeatResponse> seats(@PathVariable long id) {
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
