package com.ticketbooking.idempotency;

import java.time.Duration;
import java.time.Instant;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Deletes old keys. A client retries within seconds or minutes, so after a day nobody needs them. */
@Component
class IdempotencyCleanupJob {

	private static final Duration KEEP = Duration.ofDays(1);

	private final IdempotencyKeyRepository keys;

	IdempotencyCleanupJob(IdempotencyKeyRepository keys) {
		this.keys = keys;
	}

	@Scheduled(initialDelayString = "${app.cleanup.initial-delay}", fixedDelayString = "${app.cleanup.interval}")
	void deleteOldKeys() {
		keys.deleteOlderThan(Instant.now().minus(KEEP));
	}

}
