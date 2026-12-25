package com.ticketbooking.auth;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerExceptionResolver;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Requests are refused before they reach a controller, where the normal error handling would not see
 * them and the answer would be empty. This passes the error on, so 401 and 403 look like all others.
 */
@Component
class SecurityErrors implements AuthenticationEntryPoint, AccessDeniedHandler {

	/** These set the WWW-Authenticate header, which the standard requires. */
	private final BearerTokenAuthenticationEntryPoint notLoggedIn = new BearerTokenAuthenticationEntryPoint();

	private final BearerTokenAccessDeniedHandler notAllowed = new BearerTokenAccessDeniedHandler();

	private final HandlerExceptionResolver errorHandling;

	SecurityErrors(@Qualifier("handlerExceptionResolver") HandlerExceptionResolver errorHandling) {
		this.errorHandling = errorHandling;
	}

	@Override
	public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException ex) {
		notLoggedIn.commence(request, response, ex);
		errorHandling.resolveException(request, response, null, ex);
	}

	@Override
	public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException ex) {
		notAllowed.handle(request, response, ex);
		errorHandling.resolveException(request, response, null, ex);
	}

}
