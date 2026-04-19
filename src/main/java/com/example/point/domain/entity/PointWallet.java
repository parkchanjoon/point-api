package com.example.point.domain.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 사용자 포인트 지갑
 * - 총 잔액을 캐싱하여 빠른 조회 제공
 * - 동시성 제어: Pessimistic Write Lock 사용
 */
@Entity
@Table(name = "point_wallet")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PointWallet {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String userId;

    /** 현재 총 보유 포인트 (모든 활성 lot의 remaining_amount 합산 캐시) */
    @Column(nullable = false)
    private long totalBalance;

    public static PointWallet create(String userId) {
        PointWallet wallet = new PointWallet();
        wallet.userId = userId;
        wallet.totalBalance = 0L;
        return wallet;
    }

    public void increase(long amount) {
        this.totalBalance += amount;
    }

    public void decrease(long amount) {
        if (this.totalBalance < amount) {
            throw new IllegalStateException("포인트 잔액이 부족합니다. 현재잔액=" + this.totalBalance + ", 요청=" + amount);
        }
        this.totalBalance -= amount;
    }

    public void validateBalance(long maxBalancePerUser, long earnAmount) {
        if (this.totalBalance + earnAmount > maxBalancePerUser) {
            throw new IllegalStateException(
                    String.format("최대 보유 포인트를 초과합니다. 현재=%d, 적립요청=%d, 최대=%d",
                            this.totalBalance, earnAmount, maxBalancePerUser));
        }
    }
}
