package com.luizshop.api.auth;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface RefreshSessionRepository extends JpaRepository<RefreshSession, UUID> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select s from RefreshSession s where s.id = :id")
	Optional<RefreshSession> findByIdForUpdate(UUID id);

	@Modifying
	@Query("delete from RefreshSession s where s.id = :id")
	void revoke(UUID id);

	@Modifying
	@Query("delete from RefreshSession s where s.user = :user and s.expiresAt <= :now")
	void deleteExpired(User user, Instant now);

}
