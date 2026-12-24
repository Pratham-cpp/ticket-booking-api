package com.ticketbooking.payment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Stands in for a payment provider and always succeeds. No money moves. A real provider is a
 * slow network call, so it should not run inside a database transaction as this one does.
 */
@Service
public class MockPaymentService {

	private static final Logger log = LoggerFactory.getLogger(MockPaymentService.class);

	public void charge(long bookingId, long amountPaise) {
		log.info("Mock payment of {} paise for booking {}", amountPaise, bookingId);
	}

}
