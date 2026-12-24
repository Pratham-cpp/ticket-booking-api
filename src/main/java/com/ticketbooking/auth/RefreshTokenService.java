package com.ticketbooking.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Each refresh token works once and is swapped for a new one. If a used token comes back,
 * someone may have copied it, so every token from that login is cancelled.
 */
@Service
class RefreshTokenService {

	private final SecureRandom random = new SecureRandom();

	private final RefreshTokenRepository tokens;

	private final JwtProperties properties;

	RefreshTokenService(RefreshTokenRepository tokens, JwtProperties properties) {
		this.tokens = tokens;
		this.properties = properties;
	}

	/** The result of a successful swap: whose token it was, and the new token. */
	record Rotated(long userId, String newToken) {
	}

	/** Creates the first token of a new login and returns it. Only its hash is saved. */
	@Transactional
	String issue(long userId) {
		return create(userId, UUID.randomUUID());
	}

	/**
	 * Empty means the token was not accepted. This does not throw, because an exception
	 * would roll back the cancellation of the family.
	 */
	@Transactional
	Optional<Rotated> rotate(String rawToken) {
		var found = tokens.findByTokenHash(hash(rawToken));
		if (found.isEmpty()) {
			return Optional.empty();
		}
		var token = found.get();
		if (tokens.useOnce(token.getId(), Instant.now()) == 0) {
			tokens.revokeFamily(token.getFamilyId(), Instant.now());
			return Optional.empty();
		}
		return Optional.of(new Rotated(token.getUserId(), create(token.getUserId(), token.getFamilyId())));
	}

	/** Cancels the whole login. An unknown token is ignored, so logout always succeeds. */
	@Transactional
	void revoke(String rawToken) {
		tokens.findByTokenHash(hash(rawToken))
			.ifPresent(token -> tokens.revokeFamily(token.getFamilyId(), Instant.now()));
	}

	private String create(long userId, UUID familyId) {
		byte[] bytes = new byte[32];
		random.nextBytes(bytes);
		String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		tokens.save(new RefreshToken(userId, familyId, hash(rawToken),
				Instant.now().plus(properties.refreshTokenTtl())));
		return rawToken;
	}

	/** SHA-256 is enough here: the token is long and random, unlike a password. */
	private static String hash(String rawToken) {
		try {
			var digest = MessageDigest.getInstance("SHA-256");
			return HexFormat.of().formatHex(digest.digest(rawToken.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
