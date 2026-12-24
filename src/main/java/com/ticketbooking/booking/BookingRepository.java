package com.ticketbooking.booking;

import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads and saves bookings. A status only ever changes through one of the conditional updates
 * here, so when two changes race, exactly one of them wins.
 */
@Transactional(readOnly = true)
interface BookingRepository extends JpaRepository<Booking, Long> {

	Page<Booking> findByUserId(long userId, Pageable pageable);

	Page<Booking> findByUserIdAndEventId(long userId, long eventId, Pageable pageable);

	@Query("SELECT b.id FROM Booking b WHERE b.status = PENDING AND b.expiresAt <= :now ORDER BY b.expiresAt")
	List<Long> findOverdueIds(Instant now, Limit limit);

	/**
	 * Changes a booking to CONFIRMED, only if it is PENDING and {@code expiresAt} is after
	 * {@code now}.
	 * @return 1 if this call confirmed it, 0 if it was too late or already finished
	 */
	@Modifying(clearAutomatically = true)
	@Query("UPDATE Booking b SET b.status = CONFIRMED WHERE b.id = :id AND b.status = PENDING AND b.expiresAt > :now")
	int confirm(long id, Instant now);

	/**
	 * Changes a booking to EXPIRED, only if it is PENDING and {@code expiresAt} is not after
	 * {@code now}.
	 * @return 1 if this call expired it, 0 if it was already finished or still has time left
	 */
	@Modifying(clearAutomatically = true)
	@Query("UPDATE Booking b SET b.status = EXPIRED WHERE b.id = :id AND b.status = PENDING AND b.expiresAt <= :now")
	int expire(long id, Instant now);

	/** @return 1 if this call cancelled it, 0 if it was already cancelled or expired */
	@Modifying(clearAutomatically = true)
	@Query("UPDATE Booking b SET b.status = CANCELLED WHERE b.id = :id AND b.status IN (PENDING, CONFIRMED)")
	int cancel(long id);

	/** Feeds the unique index that allows one confirmed booking per seat. */
	@Modifying
	@Query(nativeQuery = true, value = "UPDATE booking_seats SET confirmed = :confirmed WHERE booking_id = :id")
	void setSeatsConfirmed(long id, boolean confirmed);

}
