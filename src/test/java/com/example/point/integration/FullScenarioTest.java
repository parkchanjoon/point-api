package com.example.point.integration;

import com.example.point.domain.entity.PointLot;
import com.example.point.domain.repository.PointLotRepository;
import com.example.point.domain.repository.PointWalletRepository;
import com.example.point.dto.request.CancelEarnRequest;
import com.example.point.dto.request.CancelUseRequest;
import com.example.point.dto.request.EarnRequest;
import com.example.point.dto.request.UseRequest;
import com.example.point.dto.response.CancelUseResponse;
import com.example.point.dto.response.EarnResponse;
import com.example.point.dto.response.UseResponse;
import com.example.point.exception.PointException;
import com.example.point.service.EarnService;
import com.example.point.service.UseService;
import com.example.point.service.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Transactional
@DisplayName("전체 시나리오 검증")
class FullScenarioTest {

    @Autowired EarnService earnService;
    @Autowired UseService useService;
    @Autowired WalletService walletService;
    @Autowired PointWalletRepository walletRepository;
    @Autowired PointLotRepository lotRepository;

    private String userId;

    @BeforeEach
    void setUp() {
        userId = "scenario-user-" + UUID.randomUUID();
        walletService.createWallet(userId);
    }

    // ════════════════════════════════════════════════════════
    // 1. 적립
    // ════════════════════════════════════════════════════════

    @Nested
    @DisplayName("1. 적립")
    class EarnScenario {

        @Test
        @DisplayName("1-1. 1회 적립 가능 포인트 1포인트 이상, 10만포인트 이하")
        void earnRange() {
            // 1포인트 적립 가능
            EarnResponse min = earnService.earn(new EarnRequest(userId, 1L, false, 365, null), uuid());
            assertThat(min.amount()).isEqualTo(1L);

            // 10만포인트 초과 불가 (max-earn-per-once: 100000 설정값으로 제어)
            assertThatThrownBy(() ->
                    earnService.earn(new EarnRequest(userId, 100_001L, false, 365, null), uuid())
            ).isInstanceOf(PointException.class)
             .hasMessageContaining("1회 최대 적립 포인트");
        }

        @Test
        @DisplayName("1-2. 개인 최대 보유 포인트 제한 - 하드코딩 없이 설정으로 제어")
        void maxBalanceLimit() {
            // application.yml의 max-balance-per-user: 100000 기준
            earnService.earn(new EarnRequest(userId, 100_000L, false, 365, null), uuid());
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(100_000L);

            // 초과 적립 불가
            assertThatThrownBy(() ->
                    earnService.earn(new EarnRequest(userId, 1L, false, 365, null), uuid())
            ).isInstanceOf(RuntimeException.class)
             .hasMessageContaining("최대 보유 포인트");
        }

        @Test
        @DisplayName("1-3. 적립 포인트 lot별 추적 가능")
        void earnTracking() {
            EarnResponse lotA = earnService.earn(new EarnRequest(userId, 1000L, false, 365, null), uuid());
            EarnResponse lotB = earnService.earn(new EarnRequest(userId, 500L, false, 365, null), uuid());

            // 각 lot 독립적으로 조회 가능
            assertThat(lotRepository.findByLotKey(lotA.lotKey())).isPresent();
            assertThat(lotRepository.findByLotKey(lotB.lotKey())).isPresent();

            // lot별 금액 확인
            assertThat(lotA.amount()).isEqualTo(1000L);
            assertThat(lotB.amount()).isEqualTo(500L);
        }

        @Test
        @DisplayName("1-4. 수기 지급 포인트 - MANUAL 타입으로 구분")
        void manualEarn() {
            EarnResponse system = earnService.earn(
                    new EarnRequest(userId, 1000L, false, 365, "일반 적립"), uuid());
            EarnResponse manual = earnService.earn(
                    new EarnRequest(userId, 500L, true, 365, "관리자 수기 지급"), uuid());

            assertThat(system.type()).isEqualTo("SYSTEM");
            assertThat(manual.type()).isEqualTo("MANUAL");
        }

        @Test
        @DisplayName("1-5. 만료일 최소 1일, 최대 5년 미만(1824일), 기본 365일")
        void expireDays() {
            // 기본값 365일
            EarnResponse defaultLot = earnService.earn(
                    new EarnRequest(userId, 100L, false, null, null), uuid());
            PointLot defaultEntity = lotRepository.findByLotKey(defaultLot.lotKey()).orElseThrow();
            long days = java.time.Duration.between(
                    java.time.LocalDateTime.now(), defaultEntity.getExpiredAt()).toDays();
            assertThat(days).isBetween(363L, 366L);

            // 최소 1일
            EarnResponse minLot = earnService.earn(
                    new EarnRequest(userId, 100L, false, 1, null), uuid());
            assertThat(minLot.expiredAt()).isNotNull();

            // 최대 1824일
            EarnResponse maxLot = earnService.earn(
                    new EarnRequest(userId, 100L, false, 1824, null), uuid());
            assertThat(maxLot.expiredAt()).isNotNull();

            // 0일 불가
            assertThatThrownBy(() ->
                    earnService.earn(new EarnRequest(userId, 100L, false, 0, null), uuid())
            ).isInstanceOf(PointException.class);

            // 1825일 불가
            assertThatThrownBy(() ->
                    earnService.earn(new EarnRequest(userId, 100L, false, 1825, null), uuid())
            ).isInstanceOf(PointException.class)
             .hasMessageContaining("만료일");
        }
    }

    // ════════════════════════════════════════════════════════
    // 2. 적립 취소
    // ════════════════════════════════════════════════════════

    @Nested
    @DisplayName("2. 적립 취소")
    class CancelEarnScenario {

        @Test
        @DisplayName("2-1. 적립 금액 전액 취소 가능, 일부 사용된 경우 취소 불가")
        void cancelEarn() {
            EarnResponse lot = earnService.earn(
                    new EarnRequest(userId, 1000L, false, 365, null), uuid());

            // 미사용 → 취소 가능
            EarnResponse cancelled = earnService.cancelEarn(
                    new CancelEarnRequest(lot.lotKey(), "취소"), uuid());
            assertThat(cancelled.status()).isEqualTo("CANCELLED");
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(0L);

            // 일부 사용 후 취소 불가
            EarnResponse lot2 = earnService.earn(
                    new EarnRequest(userId, 1000L, false, 365, null), uuid());
            useService.use(new UseRequest(userId, "ORDER-001", 500L), uuid());

            assertThatThrownBy(() ->
                    earnService.cancelEarn(new CancelEarnRequest(lot2.lotKey(), null), uuid())
            ).isInstanceOf(IllegalStateException.class)
             .hasMessageContaining("일부가 사용된 적립건");
        }
    }

    // ════════════════════════════════════════════════════════
    // 3. 사용
    // ════════════════════════════════════════════════════════

    @Nested
    @DisplayName("3. 사용")
    class UseScenario {

        @Test
        @DisplayName("3-1 & 3-2. 주문번호 필수, 주문별 사용 내역 추적")
        void useWithOrderNo() {
            earnService.earn(new EarnRequest(userId, 1000L, false, 365, null), uuid());

            UseResponse usage = useService.use(
                    new UseRequest(userId, "ORDER-A1234", 500L), uuid());

            assertThat(usage.orderNo()).isEqualTo("ORDER-A1234");
            assertThat(usage.totalAmount()).isEqualTo(500L);

            // 사용 상세 조회
            UseResponse detail = walletService.getUsageDetail(usage.usageKey());
            assertThat(detail.orderNo()).isEqualTo("ORDER-A1234");
            assertThat(detail.details()).hasSize(1);
            assertThat(detail.details().get(0).usedAmount()).isEqualTo(500L);
        }

        @Test
        @DisplayName("3-3. MANUAL 우선 사용, 만료일 임박 순")
        void usePriority() {
            // SYSTEM 먼저 적립
            EarnResponse systemLot = earnService.earn(
                    new EarnRequest(userId, 1000L, false, 365, "일반"), uuid());
            // MANUAL 나중에 적립
            EarnResponse manualLot = earnService.earn(
                    new EarnRequest(userId, 500L, true, 365, "수기지급"), uuid());

            // 500원 사용 → MANUAL에서 먼저 차감
            UseResponse usage = useService.use(
                    new UseRequest(userId, "ORDER-001", 500L), uuid());
            UseResponse detail = walletService.getUsageDetail(usage.usageKey());

            assertThat(detail.details()).hasSize(1);
            assertThat(detail.details().get(0).lotKey()).isEqualTo(manualLot.lotKey());
        }
    }

    // ════════════════════════════════════════════════════════
    // 4. 사용 취소
    // ════════════════════════════════════════════════════════

    @Nested
    @DisplayName("4. 사용 취소")
    class CancelUseScenario {

        @Test
        @DisplayName("4-1. 전체 또는 일부 취소 가능")
        void partialAndFullCancel() {
            earnService.earn(new EarnRequest(userId, 2000L, false, 365, null), uuid());
            UseResponse usage = useService.use(
                    new UseRequest(userId, "ORDER-001", 2000L), uuid());

            // 부분 취소 1000원
            useService.cancelUse(
                    new CancelUseRequest(usage.usageKey(), 1000L, 365, "부분취소"), uuid());
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(1000L);
            assertThat(walletService.getUsageDetail(usage.usageKey()).cancellableAmount()).isEqualTo(1000L);

            // 나머지 전액 취소
            useService.cancelUse(
                    new CancelUseRequest(usage.usageKey(), 1000L, 365, "전액취소"), uuid());
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(2000L);
            assertThat(walletService.getUsageDetail(usage.usageKey()).cancellableAmount()).isEqualTo(0L);
        }

        @Test
        @DisplayName("4-2. 만료된 포인트 사용취소 → 신규 적립(RESTORE) 처리")
        void cancelExpiredLot() {
            earnService.earn(new EarnRequest(userId, 1000L, false, 365, null), uuid());
            UseResponse usage = useService.use(
                    new UseRequest(userId, "ORDER-001", 1000L), uuid());

            // lot 강제 만료
            String lotKey = walletService.getUsageDetail(usage.usageKey())
                    .details().get(0).lotKey();
            PointLot lotEntity = lotRepository.findByLotKey(lotKey).orElseThrow();
            lotEntity.expire();
            lotRepository.save(lotEntity);

            // 사용 취소 → RESTORE 신규 적립
            CancelUseResponse cancel = useService.cancelUse(
                    new CancelUseRequest(usage.usageKey(), 1000L, 365, "취소"), uuid());

            assertThat(cancel.restoredLots()).hasSize(1);
            assertThat(cancel.restoredLots().get(0).type()).isEqualTo("RESTORE");
            assertThat(cancel.restoredLots().get(0).amount()).isEqualTo(1000L);
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(1000L);
        }
    }

    // ════════════════════════════════════════════════════════
    // 5. 전체 예시 시나리오
    // ════════════════════════════════════════════════════════

    @Test
    @DisplayName("5. 전체 예시 시나리오 - A/B 적립 → C 사용 → A 만료 → 1100원 부분취소 → E 신규적립")
    void fullScenario() {
        // ── Step 1: A - 1000원 적립 ─────────────────────
        EarnResponse lotA = earnService.earn(
                new EarnRequest(userId, 1000L, false, 365, null), uuid());
        assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(1000L);

        // ── Step 2: B - 500원 적립 ──────────────────────
        EarnResponse lotB = earnService.earn(
                new EarnRequest(userId, 500L, false, 365, null), uuid());
        assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(1500L);

        // ── Step 3: C - ORDER-A1234에서 1200원 사용 ─────
        UseResponse usageC = useService.use(
                new UseRequest(userId, "ORDER-A1234", 1200L), uuid());
        assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(300L);

        // A에서 1000원, B에서 200원 사용 확인
        UseResponse usageDetail = walletService.getUsageDetail(usageC.usageKey());
        assertThat(usageDetail.orderNo()).isEqualTo("ORDER-A1234");
        assertThat(usageDetail.details()).hasSize(2);

        long usedFromA = usageDetail.details().stream()
                .filter(d -> d.lotKey().equals(lotA.lotKey()))
                .mapToLong(UseResponse.UsageDetailItem::usedAmount).sum();
        long usedFromB = usageDetail.details().stream()
                .filter(d -> d.lotKey().equals(lotB.lotKey()))
                .mapToLong(UseResponse.UsageDetailItem::usedAmount).sum();

        assertThat(usedFromA).isEqualTo(1000L); // A에서 1000원 사용
        assertThat(usedFromB).isEqualTo(200L);  // B에서 200원 사용

        // A 잔액 0, B 잔액 300 확인
        assertThat(lotRepository.findByLotKey(lotA.lotKey()).orElseThrow().getRemainingAmount()).isEqualTo(0L);
        assertThat(lotRepository.findByLotKey(lotB.lotKey()).orElseThrow().getRemainingAmount()).isEqualTo(300L);

        // ── Step 4: A 만료 처리 ──────────────────────────
        PointLot lotAEntity = lotRepository.findByLotKey(lotA.lotKey()).orElseThrow();
        lotAEntity.expire();
        lotRepository.save(lotAEntity);
        assertThat(lotRepository.findByLotKey(lotA.lotKey()).orElseThrow().getStatus())
                .isEqualTo(PointLot.LotStatus.EXPIRED);

        // ── Step 5: C에서 1100원 부분 사용취소 ───────────
        CancelUseResponse cancelResult = useService.cancelUse(
                new CancelUseRequest(usageC.usageKey(), 1100L, 365, "부분취소"), uuid());

        // 취소 금액 확인
        assertThat(cancelResult.cancelledAmount()).isEqualTo(1100L);

        // A는 만료 → E(RESTORE) 신규 적립 (역순: B 200원 먼저, A 900원)
        assertThat(cancelResult.restoredLots()).hasSize(1);
        EarnResponse lotE = cancelResult.restoredLots().get(0);
        assertThat(lotE.type()).isEqualTo("RESTORE");
        assertThat(lotE.amount()).isEqualTo(900L);       // B 200원 처리 후 남은 900원
        assertThat(lotE.originLotKey()).isEqualTo(lotA.lotKey());

        // B는 미만료 → B에서 사용한 200원 전부 복구 (잔액 300 → 500)
        CancelUseResponse.CancelDetail cancelDetailB = cancelResult.details().stream()
                .filter(d -> d.lotKey().equals(lotB.lotKey())).findFirst().orElseThrow();
        assertThat(cancelDetailB.expired()).isFalse();
        assertThat(cancelDetailB.cancelledAmount()).isEqualTo(200L);

        // B lot remainingAmount: 300(사용후) + 200(복구) = 500
        PointLot lotBEntity = lotRepository.findByLotKey(lotB.lotKey()).orElseThrow();
        assertThat(lotBEntity.getRemainingAmount()).isEqualTo(500L);

        // 총 잔액: 300 + 900(RESTORE) + 200(B복구) = 1400
        assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(1400L);

        // C의 남은 취소 가능 금액: 100원
        UseResponse afterCancel = walletService.getUsageDetail(usageC.usageKey());
        assertThat(afterCancel.cancellableAmount()).isEqualTo(100L);
    }

    private String uuid() {
        return UUID.randomUUID().toString();
    }
}
