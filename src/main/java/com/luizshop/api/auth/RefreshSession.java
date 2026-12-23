package com.luizshop.api.auth;

import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * Família de refresh tokens, aberta no login. Só o token atual é válido.
 */
@Entity
@Table(name = "refresh_sessions")
class RefreshSession {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id")
	private User user;

	@Column(nullable = false)
	private byte[] tokenHash;

	private byte[] previousTokenHash;

	private Instant rotatedAt;

	@Column(nullable = false)
	private Instant createdAt;

	@Column(nullable = false)
	private Instant expiresAt;

	protected RefreshSession() {
	}

	RefreshSession(User user, byte[] tokenHash, Instant createdAt, Instant expiresAt) {
		this.user = user;
		this.tokenHash = tokenHash;
		this.createdAt = createdAt;
		this.expiresAt = expiresAt;
	}

	void rotate(byte[] newTokenHash, Instant now) {
		this.previousTokenHash = this.tokenHash;
		this.tokenHash = newTokenHash;
		this.rotatedAt = now;
	}

	boolean isCurrent(byte[] hash) {
		return MessageDigest.isEqual(tokenHash, hash);
	}

	boolean wasReplacedWithin(Duration window, byte[] hash, Instant now) {
		return previousTokenHash != null && MessageDigest.isEqual(previousTokenHash, hash)
				&& now.isBefore(rotatedAt.plus(window));
	}

	boolean isExpired(Instant now) {
		return !now.isBefore(expiresAt);
	}

	UUID getId() {
		return id;
	}

	User getUser() {
		return user;
	}

	Instant getExpiresAt() {
		return expiresAt;
	}

}
