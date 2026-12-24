package com.ticketbooking.event;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One row of the events table. */
@Entity
@Table(name = "events")
class Event {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private String name;

	private String venue;

	private Instant startsAt;

	@Enumerated(EnumType.STRING)
	private EventIcon iconCode;

	/** The admin who created it. Empty for events from before this was recorded. */
	private Long createdBy;

	/** Needed by JPA to load rows. Our code uses the other constructor. */
	protected Event() {
	}

	Event(String name, String venue, Instant startsAt, EventIcon iconCode, long createdBy) {
		this.name = name;
		this.venue = venue;
		this.startsAt = startsAt;
		this.iconCode = iconCode;
		this.createdBy = createdBy;
	}

	Long getId() {
		return id;
	}

	String getName() {
		return name;
	}

	String getVenue() {
		return venue;
	}

	Instant getStartsAt() {
		return startsAt;
	}

	EventIcon getIconCode() {
		return iconCode;
	}

}
