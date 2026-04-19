package com.example.point.domain.repository;

import com.example.point.domain.entity.PointUsageDetail;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface PointUsageDetailRepository extends JpaRepository<PointUsageDetail, Long> {

    /**
     * 특정 사용 거래의 detail 조회 (취소 가능한 금액 기준 내림차순)
     * 취소 시 순서: 마지막에 사용된 lot부터 역순으로 취소
     */
    @Query("""
            SELECT d FROM PointUsageDetail d
            WHERE d.pointUsage.usageKey = :usageKey
              AND d.usedAmount > d.cancelledAmount
            ORDER BY d.id DESC
            """)
    List<PointUsageDetail> findCancellableDetailsByUsageKey(@Param("usageKey") String usageKey);

    @Query("""
            SELECT d FROM PointUsageDetail d
            WHERE d.pointUsage.usageKey = :usageKey
            ORDER BY d.id DESC
            """)
    List<PointUsageDetail> findAllDetailsByUsageKey(@Param("usageKey") String usageKey);

    List<PointUsageDetail> findByLotKey(String lotKey);
}
