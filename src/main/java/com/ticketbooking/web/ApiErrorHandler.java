package com.ticketbooking.web;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.core.MethodParameter;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.validation.Errors;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DatabindException;

/**
 * Gives every error the same shape: "problem details" JSON (RFC 9457) with a title, a status and a
 * detail that can be shown to a person. If the input was wrong, "errors" lists each wrong field.
 * The class it extends already does this for the errors that Spring itself raises.
 */
@RestControllerAdvice
class ApiErrorHandler extends ResponseEntityExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(ApiErrorHandler.class);

	/** @param field the name used in the request, such as {@code rows[0].seat_count} */
	record FieldProblem(String field, String message) {
	}

	/** The request body broke a rule, and nothing else in the request has rules. */
	@Override
	protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		return invalid(ex, bodyProblems(ex.getBindingResult()), headers, status, request);
	}

	/** A parameter or header broke a rule, possibly together with the body. */
	@Override
	protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		var problems = new ArrayList<FieldProblem>();
		for (var result : ex.getParameterValidationResults()) {
			if (result instanceof Errors body) {
				problems.addAll(bodyProblems(body));
			}
			else {
				for (var error : result.getResolvableErrors()) {
					problems.add(new FieldProblem(nameOf(result.getMethodParameter()), message(error)));
				}
			}
		}
		return invalid(ex, problems, headers, status, request);
	}

	/** The body is not JSON, or a value has the wrong type, such as text where a number belongs. */
	@Override
	protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		if (ex.getCause() instanceof DatabindException cause && !cause.getPath().isEmpty()) {
			var problem = new FieldProblem(pathOf(cause.getPath()), "has a value that is not allowed here");
			return invalid(ex, List.of(problem), headers, status, request);
		}
		var body = ProblemDetail.forStatusAndDetail(status, "The request body is missing or is not valid JSON.");
		return handleExceptionInternal(ex, body, headers, status, request);
	}

	@Override
	protected ResponseEntity<Object> handleNoResourceFoundException(NoResourceFoundException ex, HttpHeaders headers,
			HttpStatusCode status, WebRequest request) {
		var body = ProblemDetail.forStatusAndDetail(status, "There is nothing at this address.");
		return handleExceptionInternal(ex, body, headers, status, request);
	}

	@ExceptionHandler
	ProblemDetail notLoggedIn(AuthenticationException ex) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED,
				ex instanceof InvalidBearerTokenException ? "Your login has expired. Log in again." : "Log in first.");
	}

	@ExceptionHandler
	ProblemDetail notAllowed(AccessDeniedException ex) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, "Your account is not allowed to do this.");
	}

	/** The database is down or too slow. 503 tells clients that trying again later makes sense. */
	@ExceptionHandler({ CannotCreateTransactionException.class, DataAccessResourceFailureException.class,
			QueryTimeoutException.class, TransactionTimedOutException.class })
	ProblemDetail databaseUnavailable(Exception ex) {
		// A warning, so that one outage does not send an error report for every request.
		log.warn("Database unavailable: {}", ex.toString());
		return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
				"The service is temporarily unavailable. Please try again in a moment.");
	}

	/** A bug. The details go to the log and to error tracking, never to the visitor. */
	@ExceptionHandler
	ProblemDetail unexpected(Exception ex) {
		log.error("Unexpected error", ex);
		return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
				"Something went wrong. Please try again.");
	}

	private ResponseEntity<Object> invalid(Exception ex, List<FieldProblem> problems, HttpHeaders headers,
			HttpStatusCode status, WebRequest request) {
		var body = ProblemDetail.forStatusAndDetail(status, "Some of the input is not valid.");
		body.setProperty("errors", problems);
		return handleExceptionInternal(ex, body, headers, status, request);
	}

	private static List<FieldProblem> bodyProblems(Errors errors) {
		return errors.getFieldErrors()
			.stream()
			.map(error -> new FieldProblem(snakeCase(error.getField()), message(error)))
			.toList();
	}

	private static String message(MessageSourceResolvable error) {
		return error.getDefaultMessage();
	}

	private static String nameOf(MethodParameter parameter) {
		var header = parameter.getParameterAnnotation(RequestHeader.class);
		return header != null ? header.value() : snakeCase(parameter.getParameterName());
	}

	/** Such as rows[0].icon_code, built from the steps rows, 0 and icon_code. */
	private static String pathOf(List<JacksonException.Reference> steps) {
		var path = new StringBuilder();
		for (var step : steps) {
			if (step.getPropertyName() == null) {
				path.append('[').append(step.getIndex()).append(']');
			}
			else {
				path.append(path.isEmpty() ? "" : ".").append(step.getPropertyName());
			}
		}
		return path.toString();
	}

	/** Java says seatCount, but clients know it as seat_count. */
	private static String snakeCase(String name) {
		return name.replaceAll("([a-z])([A-Z])", "$1_$2").toLowerCase();
	}

}
