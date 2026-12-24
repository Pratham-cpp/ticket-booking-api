package com.ticketbooking.booking;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

/** One row of the bookings table, with its rows from booking_seats. */
@Entity
@Table(name = "bookings")
class Booking {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private Long userId;

	private Long eventId;

	@Enumerated(EnumType.STRING)
	private BookingStatus status;

	private long totalPaise;

	private Instant expiresAt;

	private Instant createdAt;

	@ElementCollection
	@CollectionTable(name = "booking_seats", joinColumns = @JoinColumn(name = "booking_id"))
	private Set<BookedSeat> seats = new HashSet<>();

	/** Needed by JPA to load rows. Our code uses the other constructor. */
	protected Booking() {
	}

	/** Every booking starts as PENDING. The total is worked out here, never taken from the client. */
	Booking(long userId, long eventId, Set<BookedSeat> seats, Instant createdAt, Instant expiresAt) {
		this.userId = userId;
		this.eventId = eventId;
		this.status = BookingStatus.PENDING;
		this.totalPaise = seats.stream().mapToLong(BookedSeat::pricePaise).sum();
		this.createdAt = createdAt;
		this.expiresAt = expiresAt;
		this.seats.addAll(seats);
	}

	Long getId() {
		return id;
	}

	Long getUserId() {
		return userId;
	}

	Long getEventId() {
		return eventId;
	}

	/**
	 * The status a customer should see. A pending booking whose time is up counts as EXPIRED,
	 * even if the expiry job has not reached it yet.
	 */
	BookingStatus getStatusAt(Instant now) {
		boolean timeIsUp = status == BookingStatus.PENDING && !expiresAt.isAfter(now);
		return timeIsUp ? BookingStatus.EXPIRED : status;
	}

	Set<Long> getSeatIds() {
		return seats.stream().map(BookedSeat::seatId).collect(Collectors.toSet());
	}

	long getTotalPaise() {
		return totalPaise;
	}

	Instant getExpiresAt() {
		return expiresAt;
	}

}
