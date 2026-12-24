package com.ticketbooking.auth;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

/** Reads and saves users. */
@Transactional(readOnly = true)
interface UserRepository extends JpaRepository<User, Long> {

	/** Expects a lower-case email, because that is how emails are stored. */
	Optional<User> findByEmail(String email);

}
