package com.example.point.domain.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(
    name = "point_lot",
    indexes = {
        @Index(name = "idx_lot_user_id", columnList = "userId"),
        @Index(name = "idx_lot_status_expired", columnList = "userId, status, expiredAt")
    }
)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PointLot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String lotKey;

    @Column(nullable = false)
    private String userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private LotType type;

    @Column(nullable = false)
    private long originalAmount;

    @Column(nullable = false)
    private long remainingAmount;

    @Column(nullable = false)
    private LocalDateTime expiredAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private LotStatus status;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @Column
    private String originLotKey;

    /** 멱등성 키 */
    @Column(unique = true)
    private String idempotencyKey;

    /** 적립취소 멱등성 키 */
    @Column(unique = true)
    private String cancelIdempotencyKey;

    public enum LotType {
        SYSTEM, MANUAL, RESTORE
    }

    public enum LotStatus {
        ACTIVE, USED, CANCELLED, EXPIRED
    }

    public static PointLot create(
            String lotKey, String userId, LotType type,
            long amount, LocalDateTime expiredAt, String idempotencyKey) {
        PointLot lot = new PointLot();
        lot.lotKey = lotKey;
        lot.userId = userId;
        lot.type = type;
        lot.originalAmount = amount;
        lot.remainingAmount = amount;
        lot.expiredAt = expiredAt;
        lot.status = LotStatus.ACTIVE;
        lot.createdAt = LocalDateTime.now();
        lot.idempotencyKey = idempotencyKey;
        return lot;
    }

    public static PointLot createRestore(
            String lotKey, String userId, long amount,
            LocalDateTime expiredAt, String originLotKey) {
        PointLot lot = new PointLot();
        lot.lotKey = lotKey;
        lot.userId = userId;
        lot.type = LotType.RESTORE;
        lot.originalAmount = amount;
        lot.remainingAmount = amount;
        lot.expiredAt = expiredAt;
        lot.status = LotStatus.ACTIVE;
        lot.createdAt = LocalDateTime.now();
        lot.originLotKey = originLotKey;
        return lot;
    }

    public void use(long amount) {
        if (this.remainingAmount < amount) {
            throw new IllegalStateException("lot 잔액 부족. lotKey=" + lotKey + ", remaining=" + remainingAmount);
        }
        this.remainingAmount -= amount;
        if (this.remainingAmount == 0) {
            this.status = LotStatus.USED;
        }
    }

    public void restore(long amount) {
        this.remainingAmount += amount;
        if (this.status == LotStatus.USED) {
            this.status = LotStatus.ACTIVE;
        }
    }

    /** 적립 취소 - cancelIdempotencyKey 저장으로 동시 중복 취소 방지 */
    public void cancel(String cancelIdempotencyKey) {
        if (this.originalAmount != this.remainingAmount) {
            throw new IllegalStateException(
                    "일부가 사용된 적립건은 취소할 수 없습니다. lotKey=" + lotKey +
                    ", original=" + originalAmount + ", remaining=" + remainingAmount);
        }
        if (this.status != LotStatus.ACTIVE) {
            throw new IllegalStateException("취소 가능한 상태가 아닙니다. lotKey=" + lotKey + ", status=" + status);
        }
        this.remainingAmount = 0;
        this.status = LotStatus.CANCELLED;
        this.cancelIdempotencyKey = cancelIdempotencyKey;
    }

    public void expire() {
        this.status = LotStatus.EXPIRED;
    }

    public boolean isExpired() {
        return this.expiredAt.isBefore(LocalDateTime.now()) || this.status == LotStatus.EXPIRED;
    }

    public boolean isFullyUsed() {
        return this.remainingAmount == 0;
    }
}