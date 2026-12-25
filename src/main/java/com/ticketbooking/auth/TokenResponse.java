package com.ticketbooking.auth;

import io.swagger.v3.oas.annotations.media.Schema;

/** What a client gets after logging in or refreshing. {@code expiresIn} is in seconds. */
record TokenResponse(@Schema(example = "eyJhbGciOiJIUzI1NiJ9...") String accessToken,
		@Schema(example = "Bearer") String tokenType, @Schema(example = "900") long expiresIn,
		@Schema(example = "q3Zk0n1v...") String refreshToken) {
}
