package com.ticketbooking.web;

import java.io.IOException;
import java.time.Duration;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Gives every request a random ID, and writes one line about it when it is done. The ID is on
 * every log line of that request and in the answer, so a user's problem can be found in the logs.
 * Runs before everything else, so that refused logins are logged too.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class RequestLogFilter extends OncePerRequestFilter {

	static final String HEADER = "X-Request-Id";

	private static final String LOG_FIELD = "request_id";

	private static final Logger log = LoggerFactory.getLogger(RequestLogFilter.class);

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		// Always our own ID. One sent by the visitor could be a copy, or anything at all.
		var id = UUID.randomUUID().toString();
		response.setHeader(HEADER, id);
		long start = System.nanoTime();
		try (var _ = MDC.putCloseable(LOG_FIELD, id)) {
			chain.doFilter(request, response);
			// The address without its parameters, and no body, so nothing private ends up here.
			log.atInfo()
				.addKeyValue("method", request.getMethod())
				.addKeyValue("path", request.getRequestURI())
				.addKeyValue("status", response.getStatus())
				.addKeyValue("duration_ms", Duration.ofNanos(System.nanoTime() - start).toMillis())
				.log("Request finished");
		}
	}

	/** The hosting provider checks the health every few seconds, which would drown out the rest. */
	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return request.getRequestURI().startsWith("/actuator/health");
	}

}
