package com.ticketbooking.booking;

import jakarta.persistence.Embeddable;

/**
 * One row of the booking_seats table. Keeps its own copy of the price, so a later price
 * change does not alter old bookings.
 */
@Embeddable
record BookedSeat(long seatId, long pricePaise) {
}
