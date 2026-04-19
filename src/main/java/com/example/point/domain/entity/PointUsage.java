package com.example.point.domain.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 포인트 사용 거래
 * - 주문번호 기반으로 포인트 사용 기록
 * - 부분 취소 지원 (cancelledAmount 누적)
 */
@Entity
@Table(
    name = "point_usage",
    indexes = {
        @Index(name = "idx_usage_user_id", columnList = "userId"),
        @Index(name = "idx_usage_order_no", columnList = "orderNo"),
        @Index(name = "idx_usage_idempotency", columnList = "idempotencyKey", unique = true)
    }
)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PointUsage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 사용 식별 키 (pointKey: C...) */
    @Column(nullable = false, unique = true)
    private String usageKey;

    @Column(nullable = false)
    private String userId;

    /** 주문번호 */
    @Column(nullable = false)
    private String orderNo;

    /** 총 사용 포인트 */
    @Column(nullable = false)
    private long totalAmount;

    /** 누적 취소된 포인트 */
    @Column(nullable = false)
    private long cancelledAmount;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false, unique = true)
    private String idempotencyKey;

    /** 사용취소 멱등성 키 */
    @Column(unique = true)
    private String cancelIdempotencyKey;

    @OneToMany(mappedBy = "pointUsage", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    private List<PointUsageDetail> details = new ArrayList<>();

    public static PointUsage create(String usageKey, String userId, String orderNo, long totalAmount, String idempotencyKey) {
        PointUsage usage = new PointUsage();
        usage.usageKey = usageKey;
        usage.userId = userId;
        usage.orderNo = orderNo;
        usage.totalAmount = totalAmount;
        usage.cancelledAmount = 0L;
        usage.createdAt = LocalDateTime.now();
        usage.idempotencyKey = idempotencyKey;
        return usage;
    }

    /** detail 추가 */
    public void addDetail(PointUsageDetail detail) {
        this.details.add(detail);
    }

    /** 취소 가능한 잔여 금액 */
    public long getCancellableAmount() {
        return this.totalAmount - this.cancelledAmount;
    }

    /** 부분/전체 취소 처리 */
    public void cancel(long cancelAmount, String cancelIdempotencyKey) {
        if (cancelAmount <= 0) {
            throw new IllegalArgumentException("취소금액은 0보다 커야 합니다.");
        }
        if (this.getCancellableAmount() < cancelAmount) {
            throw new IllegalStateException(
                    String.format("취소 가능 금액을 초과합니다. 취소가능=%d, 요청=%d",
                            getCancellableAmount(), cancelAmount));
        }
        this.cancelledAmount += cancelAmount;
        this.cancelIdempotencyKey = cancelIdempotencyKey;
    }
}
