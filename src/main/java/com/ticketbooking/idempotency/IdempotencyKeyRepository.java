package com.ticketbooking.idempotency;

import java.sql.Timestamp;
import java.time.Instant;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reads and writes the idempotency_keys table. */
@Repository
class IdempotencyKeyRepository {

	private final JdbcClient jdbc;

	IdempotencyKeyRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	record StoredKey(String requestHash, String response) {
	}

	/**
	 * Tries to be the first to use this key. If another request is using it right now,
	 * PostgreSQL makes this call wait until that request commits or rolls back.
	 * @return true if this request is the first, false if the key was already used
	 */
	boolean claim(long userId, String key, String requestHash) {
		return jdbc.sql("""
				INSERT INTO idempotency_keys (user_id, key, request_hash) VALUES (?, ?, ?)
				ON CONFLICT DO NOTHING
				""").params(userId, key, requestHash).update() == 1;
	}

	StoredKey find(long userId, String key) {
		return jdbc.sql("SELECT request_hash, response FROM idempotency_keys WHERE user_id = ? AND key = ?")
			.params(userId, key)
			.query(StoredKey.class)
			.single();
	}

	void saveResponse(long userId, String key, String response) {
		jdbc.sql("UPDATE idempotency_keys SET response = ? WHERE user_id = ? AND key = ?")
			.params(response, userId, key)
			.update();
	}

	void deleteOlderThan(Instant time) {
		jdbc.sql("DELETE FROM idempotency_keys WHERE created_at < ?").param(Timestamp.from(time)).update();
	}

}
