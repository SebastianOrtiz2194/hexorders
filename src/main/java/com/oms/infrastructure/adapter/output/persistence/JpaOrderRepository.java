package com.oms.infrastructure.adapter.output.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.UUID;

@Repository
public interface JpaOrderRepository extends JpaRepository<OrderJpaEntity, UUID> {
    
    Page<OrderJpaEntity> findByStatus(String status, Pageable pageable);

    @Modifying
    @Query("""
            UPDATE OrderJpaEntity o SET o.status = :status, o.updatedAt = :updatedAt, o.version = o.version + 1
            WHERE o.id = :id AND o.version = :version""")
    int updateStatus(UUID id, Long version, String status, LocalDateTime updatedAt);
}
