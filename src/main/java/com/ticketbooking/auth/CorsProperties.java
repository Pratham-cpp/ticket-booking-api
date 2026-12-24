package com.ticketbooking.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * The one website whose pages may call this API from a browser. The app refuses to start if it
 * is missing, is a wildcard, or ends with a slash, because browsers send it without one.
 */
@Validated
@ConfigurationProperties("app.cors")
record CorsProperties(@NotNull @Pattern(regexp = "https?://[a-zA-Z0-9.-]+(:\\d+)?") String allowedOrigin) {
}
