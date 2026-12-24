package com.ticketbooking.auth;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One row of the refresh_tokens table. Holds a hash, never the token itself. */
@Entity
@Table(name = "refresh_tokens")
class RefreshToken {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private Long userId;

	private UUID familyId;

	private String tokenHash;

	private Instant expiresAt;

	private Instant revokedAt;

	/** Needed by JPA to load rows. Our code uses the other constructor. */
	protected RefreshToken() {
	}

	RefreshToken(Long userId, UUID familyId, String tokenHash, Instant expiresAt) {
		this.userId = userId;
		this.familyId = familyId;
		this.tokenHash = tokenHash;
		this.expiresAt = expiresAt;
	}

	Long getId() {
		return id;
	}

	Long getUserId() {
		return userId;
	}

	UUID getFamilyId() {
		return familyId;
	}

}
