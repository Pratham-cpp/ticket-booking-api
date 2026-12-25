package com.ticketbooking.auth;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

/** Reads, saves and cancels refresh tokens. */
@Transactional(readOnly = true)
interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

	Optional<RefreshToken> findByTokenHash(String tokenHash);

	/** Returns 1 if this call used up the token, 0 if it was already used or has expired. */
	@Modifying
	@Query("""
			UPDATE RefreshToken t SET t.revokedAt = :now
			WHERE t.id = :id AND t.revokedAt IS NULL AND t.expiresAt > :now
			""")
	int useOnce(long id, Instant now);

	/** Cancels every token that came from the same login. */
	@Modifying
	@Query("UPDATE RefreshToken t SET t.revokedAt = :now WHERE t.familyId = :familyId AND t.revokedAt IS NULL")
	void revokeFamily(UUID familyId, Instant now);

	@Modifying
	@Query("DELETE FROM RefreshToken t WHERE t.expiresAt < :now")
	void deleteExpired(Instant now);

}
