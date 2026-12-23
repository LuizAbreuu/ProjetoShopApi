package com.luizshop.api.order;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface OrderRepository extends JpaRepository<Order, Long> {

	Page<Order> findByUserId(Long userId, Pageable pageable);

	Optional<Order> findByIdAndUserId(Long id, Long userId);

	Optional<Order> findByUserIdAndIdempotencyKey(Long userId, String idempotencyKey);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select o from Order o where o.id = :id")
	Optional<Order> findByIdForUpdate(long id);

	@Query("""
			select o.id from Order o
			where o.status = OrderStatus.PENDING and o.checkoutSessionId is null and o.createdAt < :before
			order by o.id""")
	List<Long> findAbandonedBefore(Instant before);

	@Query("""
			select o from Order o
			where o.status = OrderStatus.PENDING and o.checkoutSessionId is not null and o.paymentIssue is null
				and o.checkoutExpiresAt < :before
			order by o.id""")
	List<Order> findOverdueBefore(Instant before);

}
