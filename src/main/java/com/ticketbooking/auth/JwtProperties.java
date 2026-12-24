package com.ticketbooking.auth;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** The app refuses to start if the secret is missing or too short to be safe. */
@Validated
@ConfigurationProperties("app.jwt")
record JwtProperties(@NotNull @Size(min = 32) String secret, @NotNull Duration accessTokenTtl,
		@NotNull Duration refreshTokenTtl) {
}
