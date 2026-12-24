package com.ticketbooking.auth;

/** {@code expiresIn} is the access token's lifetime in seconds. */
record TokenResponse(String accessToken, String tokenType, long expiresIn, String refreshToken) {
}
