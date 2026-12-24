package com.ticketbooking.auth;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Not transactional as a whole: BCrypt is slow on purpose, and a transaction would hold a
 * database connection while it runs.
 */
@Service
class AuthService {

	private static final int BCRYPT_MAX_BYTES = 72;

	private final UserRepository users;

	private final RefreshTokenService refreshTokens;

	private final PasswordEncoder passwordEncoder;

	private final JwtEncoder jwtEncoder;

	private final JwtProperties properties;

	AuthService(UserRepository users, RefreshTokenService refreshTokens, PasswordEncoder passwordEncoder,
			JwtEncoder jwtEncoder, JwtProperties properties) {
		this.users = users;
		this.refreshTokens = refreshTokens;
		this.passwordEncoder = passwordEncoder;
		this.jwtEncoder = jwtEncoder;
		this.properties = properties;
	}

	/** Always creates a USER. The API has no way to create an admin. */
	User signup(String email, String password) {
		if (password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password must be at most 72 bytes");
		}
		var user = new User(normalise(email), passwordEncoder.encode(password), Role.USER);
		try {
			return users.save(user);
		}
		catch (DataIntegrityViolationException ex) {
			// The unique constraint decides, so two signups at the same moment are safe.
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Email is already registered", ex);
		}
	}

	/** Checks the password, then starts a new login with its own refresh token. */
	TokenResponse login(String email, String password) {
		// Same answer for an unknown email and a wrong password.
		var user = users.findByEmail(normalise(email))
			.filter(found -> passwordEncoder.matches(password, found.getPasswordHash()))
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password"));
		return tokensFor(user, refreshTokens.issue(user.getId()));
	}

	/** Swaps a refresh token for a new pair of tokens. The old one stops working. */
	TokenResponse refresh(String refreshToken) {
		var rotated = refreshTokens.rotate(refreshToken)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid refresh token"));
		// Reads the user again, so a changed role takes effect here.
		return tokensFor(users.findById(rotated.userId()).orElseThrow(), rotated.newToken());
	}

	/** Cancels the refresh token. An access token already issued works until it expires. */
	void logout(String refreshToken) {
		refreshTokens.revoke(refreshToken);
	}

	private TokenResponse tokensFor(User user, String refreshToken) {
		var now = Instant.now();
		var claims = JwtClaimsSet.builder()
			.issuer(JwtConfig.ISSUER)
			.subject(user.getId().toString())
			.issuedAt(now)
			.expiresAt(now.plus(properties.accessTokenTtl()))
			.claim(JwtConfig.ROLE_CLAIM, user.getRole().name())
			.build();
		var header = JwsHeader.with(MacAlgorithm.HS256).build();
		var accessToken = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
		return new TokenResponse(accessToken, "Bearer", properties.accessTokenTtl().toSeconds(), refreshToken);
	}

	/** Makes A@x.com and a@x.com the same account. */
	private static String normalise(String email) {
		return email.toLowerCase(Locale.ROOT);
	}

}
