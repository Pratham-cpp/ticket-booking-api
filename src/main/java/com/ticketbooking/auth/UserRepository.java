package com.ticketbooking.auth;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

/** Reads and saves users. */
interface UserRepository extends JpaRepository<User, Long> {

	/** Expects a lower-case email, because that is how emails are stored. */
	Optional<User> findByEmail(String email);

}
