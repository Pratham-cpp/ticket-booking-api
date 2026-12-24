package com.ticketbooking;

import java.time.Instant;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

/** Makes properly signed access tokens, so tests can skip signup and login. */
public final class TestTokens {

	private TestTokens() {
	}

	public static String create(JwtEncoder encoder, long userId, String role, Instant expiresAt) {
		var claims = JwtClaimsSet.builder()
			.issuer("ticket-booking-api")
			.subject(Long.toString(userId))
			.issuedAt(expiresAt.minusSeconds(900))
			.expiresAt(expiresAt)
			.claim("role", role)
			.build();
		var header = JwsHeader.with(MacAlgorithm.HS256).build();
		return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
	}

}
