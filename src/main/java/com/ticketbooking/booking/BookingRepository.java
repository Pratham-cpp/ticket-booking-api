package com.ticketbooking.booking;

import org.springframework.data.jpa.repository.JpaRepository;

/** Reads and saves bookings. */
interface BookingRepository extends JpaRepository<Booking, Long> {

}
