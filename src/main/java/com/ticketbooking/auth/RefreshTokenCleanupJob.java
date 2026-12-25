package com.ticketbooking.auth;

import java.time.Instant;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deletes expired refresh tokens. Used ones stay until they expire, because seeing one again is how
 * a stolen token is noticed.
 */
@Component
class RefreshTokenCleanupJob {

	private final RefreshTokenRepository tokens;

	RefreshTokenCleanupJob(RefreshTokenRepository tokens) {
		this.tokens = tokens;
	}

	@Scheduled(initialDelayString = "${app.cleanup.initial-delay}", fixedDelayString = "${app.cleanup.interval}")
	@Transactional
	public void deleteExpiredTokens() {
		tokens.deleteExpired(Instant.now());
	}

}
