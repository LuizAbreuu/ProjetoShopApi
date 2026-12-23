package com.luizshop.api.product;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface ProductRepository extends JpaRepository<Product, Long> {

	@Modifying
	@Query("update Product p set p.stock = p.stock - :quantity where p.id = :id and p.stock >= :quantity")
	int reserve(long id, int quantity);

	@Modifying
	@Query("update Product p set p.stock = p.stock + :quantity where p.id = :id")
	void release(long id, int quantity);

}
