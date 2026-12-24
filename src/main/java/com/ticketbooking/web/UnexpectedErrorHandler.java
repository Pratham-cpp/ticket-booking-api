package com.ticketbooking.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Handles what the endpoints did not plan for. Spring already answers the expected errors. */
@RestControllerAdvice
class UnexpectedErrorHandler {

	private static final Logger log = LoggerFactory.getLogger(UnexpectedErrorHandler.class);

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

}
