package com.ticketbooking.auth;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import jakarta.servlet.DispatcherType;

/** Decides who can call which URL, and how passwords are hashed. */
@Configuration
@EnableConfigurationProperties(CorsProperties.class)
class SecurityConfig {

	/**
	 * The access rules. They are checked from top to bottom, and the first match wins.
	 * Anything not listed needs a login, so a new endpoint is never public by accident.
	 */
	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, SecurityErrors errors) throws Exception {
		return http
			// CSRF attacks rely on cookies being sent automatically. This API uses none.
			.csrf(AbstractHttpConfigurer::disable)
			.cors(Customizer.withDefaults())
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.authorizeHttpRequests(requests -> requests
				// Without this, an internal error would be reported as 401.
				.dispatcherTypeMatchers(DispatcherType.ERROR)
				.permitAll()
				.requestMatchers("/api/v1/auth/**", "/actuator/health/**", "/actuator/info", "/v3/api-docs/**",
						"/swagger-ui/**", "/swagger-ui.html")
				.permitAll()
				.requestMatchers(HttpMethod.GET, "/api/v1/events", "/api/v1/events/{id:\\d+}",
						"/api/v1/events/*/seats")
				.permitAll()
				.requestMatchers(HttpMethod.POST, "/api/v1/events")
				.hasRole(Role.ADMIN.name())
				.requestMatchers(HttpMethod.GET, "/api/v1/events/hosted")
				.hasRole(Role.ADMIN.name())
				.requestMatchers("/actuator/metrics/**")
				.hasRole(Role.ADMIN.name())
				.anyRequest()
				.authenticated())
			.exceptionHandling(handling -> handling.authenticationEntryPoint(errors).accessDeniedHandler(errors))
			.oauth2ResourceServer(server -> server.jwt(Customizer.withDefaults())
				.authenticationEntryPoint(errors)
				.accessDeniedHandler(errors))
			.build();
	}

	/**
	 * Browsers stop a page on one website from calling another unless that other site agrees.
	 * This agrees for our UI only. It does not protect the API from tools like curl, which
	 * ignore CORS. That is the job of the access rules above.
	 */
	@Bean
	CorsConfigurationSource corsConfigurationSource(CorsProperties properties) {
		var cors = new CorsConfiguration();
		cors.setAllowedOrigins(List.of(properties.allowedOrigin()));
		cors.setAllowedMethods(List.of("GET", "POST"));
		cors.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE, "Idempotency-Key"));
		// Lets the UI show the ID that finds this request in the logs.
		cors.setExposedHeaders(List.of("X-Request-Id"));
		// How long a browser may remember this answer before asking again.
		cors.setMaxAge(Duration.ofHours(1));
		var source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/api/**", cors);
		return source;
	}

	/** BCrypt is slow on purpose, which makes guessing stolen hashes expensive. */
	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}

}
