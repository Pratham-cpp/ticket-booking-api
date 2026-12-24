package com.ticketbooking;

import java.util.TimeZone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Starts the application. */
@SpringBootApplication
public class TicketBookingApiApplication {

	public static void main(String[] args) {
		// The PostgreSQL driver sends the JVM's time zone when it connects. Windows can
		// report old names such as Asia/Calcutta, which the Docker image rejects.
		TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
		SpringApplication.run(TicketBookingApiApplication.class, args);
	}

}
