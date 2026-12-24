package com.ticketbooking.event;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/** One row of the seats table: a single seat at a single event. */
@Entity
@Table(name = "seats")
class Seat {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private Long eventId;

	private String label;

	private long pricePaise;

	@Enumerated(EnumType.STRING)
	private SeatStatus status;

	private Instant heldUntil;

	@Version
	private long version;

	/** Needed by JPA to load rows. Seats are created by {@link SeatRepository#createRow}. */
	protected Seat() {
	}

	Long getId() {
		return id;
	}

	String getLabel() {
		return label;
	}

	long getPricePaise() {
		return pricePaise;
	}

	/**
	 * The status a customer should see. A hold that has ended counts as AVAILABLE, even if the
	 * row still says HELD.
	 */
	SeatStatus getStatusAt(Instant now) {
		boolean holdEnded = status == SeatStatus.HELD && heldUntil.isBefore(now);
		return holdEnded ? SeatStatus.AVAILABLE : status;
	}

}
