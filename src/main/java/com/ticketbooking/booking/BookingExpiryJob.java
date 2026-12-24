package com.ticketbooking.booking;

import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.TransactionException;

/**
 * Regularly marks overdue bookings as EXPIRED and frees their seats. It only tidies up: a seat
 * whose hold has ended can be booked again even before this runs.
 */
@Configuration
@EnableScheduling
class BookingExpiryJob {

	private static final Logger log = LoggerFactory.getLogger(BookingExpiryJob.class);

	/** Keeps one run short. Anything left over is picked up by the next run. */
	private static final Limit BATCH = Limit.of(100);

	private final BookingRepository bookings;

	private final BookingService bookingService;

	BookingExpiryJob(BookingRepository bookings, BookingService bookingService) {
		this.bookings = bookings;
		this.bookingService = bookingService;
	}

	/** Each booking has its own transaction, so one failure does not stop the rest. */
	@Scheduled(initialDelayString = "${app.booking.expiry-check-interval}",
			fixedDelayString = "${app.booking.expiry-check-interval}")
	void expireOverdueBookings() {
		var now = Instant.now();
		List<Long> overdue;
		try {
			overdue = bookings.findOverdueIds(now, BATCH);
		}
		catch (TransactionException | DataAccessException ex) {
			// Usually the database is down. The next run tries again.
			log.warn("Could not look for overdue bookings: {}", ex.toString());
			return;
		}
		for (long bookingId : overdue) {
			try {
				bookingService.expire(bookingId, now);
			}
			catch (RuntimeException ex) {
				log.error("Could not expire booking {}", bookingId, ex);
			}
		}
	}

}
