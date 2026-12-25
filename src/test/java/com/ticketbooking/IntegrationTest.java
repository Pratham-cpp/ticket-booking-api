package com.ticketbooking;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.UseMainMethod;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

/**
 * Starts the whole app, through its main method, against a real PostgreSQL. Test classes
 * share one running app and database.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(useMainMethod = UseMainMethod.ALWAYS,
		properties = { "app.jwt.secret=a-secret-used-only-by-the-automated-tests",
				"app.cors.allowed-origin=https://ui.example.com",
				// Tests run the expiry job themselves, so it cannot change data at random moments.
				"app.booking.expiry-check-interval=1h", "app.cleanup.initial-delay=1h" })
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
public @interface IntegrationTest {

}
