package com.example.point.domain.repository;

import com.example.point.domain.entity.PointLot;
import com.example.point.domain.entity.PointLot.LotStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PointLotRepository extends JpaRepository<PointLot, Long> {

    Optional<PointLot> findByLotKey(String lotKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT l FROM PointLot l WHERE l.lotKey = :lotKey")
    Optional<PointLot> findByLotKeyWithLock(@Param("lotKey") String lotKey);

    Optional<PointLot> findByIdempotencyKey(String idempotencyKey);

    Optional<PointLot> findByCancelIdempotencyKey(String cancelIdempotencyKey);

    Page<PointLot> findByUserIdOrderByCreatedAtDesc(String userId, Pageable pageable);

    @Query("""
            SELECT l FROM PointLot l
            WHERE l.userId = :userId
              AND l.status = 'ACTIVE'
              AND l.expiredAt > CURRENT_TIMESTAMP
            ORDER BY
                CASE l.type WHEN 'MANUAL' THEN 0 ELSE 1 END ASC,
                l.expiredAt ASC
            """)
    List<PointLot> findUsableLotsByPriority(@Param("userId") String userId);

    boolean existsByIdempotencyKey(String idempotencyKey);
}