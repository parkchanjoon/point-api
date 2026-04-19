package com.example.point.domain.repository;

import com.example.point.domain.entity.PointUsage;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PointUsageRepository extends JpaRepository<PointUsage, Long> {

    Optional<PointUsage> findByUsageKey(String usageKey);

    Optional<PointUsage> findByIdempotencyKey(String idempotencyKey);

    Optional<PointUsage> findByCancelIdempotencyKey(String cancelIdempotencyKey);

    Page<PointUsage> findByUserIdOrderByCreatedAtDesc(String userId, Pageable pageable);

    @Query("SELECT u FROM PointUsage u JOIN FETCH u.details WHERE u.usageKey = :usageKey")
    Optional<PointUsage> findByUsageKeyWithDetails(@Param("usageKey") String usageKey);
}
