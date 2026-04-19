package com.example.point.domain.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 포인트 사용-적립 연결 상세
 * - "어떤 사용 거래에서 어떤 lot을 얼마나 사용했는지" 추적
 * - 예: 사용C → lotA에서 1000원, lotB에서 200원
 * - 부분취소 지원: cancelledAmount 누적
 */
@Entity
@Table(
    name = "point_usage_detail",
    indexes = {
        @Index(name = "idx_detail_usage_key", columnList = "usageKey"),
        @Index(name = "idx_detail_lot_key", columnList = "lotKey")
    }
)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PointUsageDetail {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "usageKey", referencedColumnName = "usageKey", nullable = false)
    private PointUsage pointUsage;

    /** 사용된 적립 lot 키 */
    @Column(nullable = false)
    private String lotKey;

    /** 이 lot에서 사용한 금액 */
    @Column(nullable = false)
    private long usedAmount;

    /** 이 lot에서 취소된 누적 금액 */
    @Column(nullable = false)
    private long cancelledAmount;

    public static PointUsageDetail create(PointUsage usage, String lotKey, long usedAmount) {
        PointUsageDetail detail = new PointUsageDetail();
        detail.pointUsage = usage;
        detail.lotKey = lotKey;
        detail.usedAmount = usedAmount;
        detail.cancelledAmount = 0L;
        return detail;
    }

    /** 취소 가능한 잔여 금액 */
    public long getCancellableAmount() {
        return this.usedAmount - this.cancelledAmount;
    }

    /** 부분/전체 취소 */
    public void cancel(long amount) {
        if (this.getCancellableAmount() < amount) {
            throw new IllegalStateException(
                    "detail 취소 가능 금액 초과. lotKey=" + lotKey +
                    ", cancellable=" + getCancellableAmount() + ", requested=" + amount);
        }
        this.cancelledAmount += amount;
    }
}
