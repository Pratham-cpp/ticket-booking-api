package com.ticketbooking.idempotency;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.Supplier;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.json.JsonMapper;

/**
 * Makes it safe to send the same request twice, for example when the first answer was lost.
 * The work is done once, and every repeat gets the first answer again.
 */
@Service
public class IdempotencyService {

	private final IdempotencyKeyRepository keys;

	private final JsonMapper json;

	IdempotencyService(IdempotencyKeyRepository keys, JsonMapper json) {
		this.keys = keys;
		this.json = json;
	}

	/**
	 * Runs {@code action} only if this user has not used {@code key} before. The key, the
	 * response and the work itself are saved in one transaction. If the action throws, the key
	 * is rolled back too, so the client can try again with the same key.
	 * @param request describes what is being asked for, so that reusing a key for something
	 * else can be refused with a 409
	 * @param type the class of the response, needed to read a saved one back
	 */
	@Transactional
	public <T> T runOnce(long userId, String key, String request, Class<T> type, Supplier<T> action) {
		String requestHash = hash(request);

		if (keys.claim(userId, key, requestHash)) {
			// First time: do the work, then remember the answer.
			T response = action.get();
			keys.saveResponse(userId, key, json.writeValueAsString(response));
			return response;
		}

		// Seen before: check it is the same request, then return the old answer.
		var stored = keys.find(userId, key);
		if (!stored.requestHash().equals(requestHash)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "This key was used for another request");
		}
		return json.readValue(stored.response(), type);
	}

	/** A fixed-length fingerprint of the request. Different requests get different ones. */
	private static String hash(String request) {
		try {
			var digest = MessageDigest.getInstance("SHA-256");
			return HexFormat.of().formatHex(digest.digest(request.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
