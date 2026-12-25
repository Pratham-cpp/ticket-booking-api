package com.ticketbooking;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.config.ScheduledTaskHolder;

/** Checks that old rows are deleted, and rows that are still needed are not. */
@IntegrationTest
class CleanupTests {

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ScheduledTaskHolder scheduled;

	@Test
	void deletesOnlyOldKeysAndExpiredTokens() {
		long userId = jdbc.queryForObject("""
				INSERT INTO users (email, password_hash, role) VALUES (?, 'unused', 'USER') RETURNING id""", Long.class,
				UUID.randomUUID() + "@example.com");
		jdbc.update("""
				INSERT INTO idempotency_keys (user_id, key, request_hash, created_at)
				VALUES (?, 'old', 'x', now() - interval '25 hours'), (?, 'recent', 'x', now() - interval '23 hours')""",
				userId, userId);
		jdbc.update("""
				INSERT INTO refresh_tokens (user_id, family_id, token_hash, expires_at, revoked_at)
				VALUES (?, gen_random_uuid(), 'cleanup-expired', now() - interval '1 minute', NULL),
				(?, gen_random_uuid(), 'cleanup-used', now() + interval '1 day', now())""", userId, userId);

		// Runs the real scheduled jobs, so this also proves that they are scheduled.
		scheduled.getScheduledTasks()
			.stream()
			.filter(task -> task.toString().contains("Cleanup"))
			.forEach(task -> task.getTask().getRunnable().run());

		assertThat(jdbc.queryForList("SELECT key FROM idempotency_keys WHERE user_id = ?", String.class, userId))
			.containsExactly("recent");
		assertThat(jdbc.queryForList("SELECT token_hash FROM refresh_tokens WHERE user_id = ?", String.class, userId))
			.containsExactly("cleanup-used");
	}

}
