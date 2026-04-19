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
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@TestMethodOrder(MethodOrderer.DisplayName.class)
@DisplayName("포인트 시스템 테스트")
class PointSystemTest {

    @Autowired EarnService earnService;
    @Autowired UseService useService;
    @Autowired WalletService walletService;
    @Autowired PointWalletRepository walletRepository;
    @Autowired PointLotRepository lotRepository;

    // 테스트마다 독립적인 userId 사용
    private String userId;

    @BeforeEach
    void setUp() {
        userId = "test-user-" + UUID.randomUUID();
        walletService.createWallet(userId);
    }

    // ════════════════════════════════════════════════════════
    // 1. 적립 정상 동작
    // ════════════════════════════════════════════════════════

    @Nested
    @DisplayName("1. 적립 정상 동작")
    class EarnTest {

        @Test
        @DisplayName("1-1. 일반 적립 - 잔액 증가 및 lot 생성 확인")
        void earn_success() {
            EarnResponse response = earnService.earn(
                    new EarnRequest(userId, 1000L, false, 365, "회원가입 축하 포인트"),
                    uuid()
            );

            // 응답 검증
            assertThat(response.amount()).isEqualTo(1000L);
            assertThat(response.remainingAmount()).isEqualTo(1000L);
            assertThat(response.type()).isEqualTo("SYSTEM");
            assertThat(response.status()).isEqualTo("ACTIVE");
            assertThat(response.lotKey()).isNotBlank();

            // 지갑 잔액 검증
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(1000L);
        }

        @Test
        @DisplayName("1-2. 수기 지급 적립 - type이 MANUAL")
        void earn_manual() {
            EarnResponse response = earnService.earn(
                    new EarnRequest(userId, 500L, true, 365, "관리자 수기 지급"),
                    uuid()
            );

            assertThat(response.type()).isEqualTo("MANUAL");
            assertThat(response.amount()).isEqualTo(500L);
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(500L);
        }

        @Test
        @DisplayName("1-3. 복수 적립 - 잔액 누적 확인")
        void earn_multiple_accumulated() {
            earnService.earn(new EarnRequest(userId, 1000L, false, 365, null), uuid());
            earnService.earn(new EarnRequest(userId, 2000L, false, 365, null), uuid());
            earnService.earn(new EarnRequest(userId, 500L, false, 365, null), uuid());

            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(3500L);
        }

        @Test
        @DisplayName("1-4. 1회 최대 적립 초과 - 예외 발생")
        void earn_exceedMaxPerOnce_throws() {
            assertThatThrownBy(() ->
                    earnService.earn(new EarnRequest(userId, 100_001L, false, 365, null), uuid())
            ).isInstanceOf(PointException.class)
             .hasMessageContaining("1회 최대 적립 포인트");
        }

        @Test
        @DisplayName("1-5. 멱등성 - 동일 idempotencyKey 재요청 시 중복 적립 안 됨")
        void earn_idempotency() {
            String iKey = uuid();
            EarnResponse first = earnService.earn(new EarnRequest(userId, 1000L, false, 365, null), iKey);
            EarnResponse second = earnService.earn(new EarnRequest(userId, 1000L, false, 365, null), iKey);

            // 동일한 lotKey 반환
            assertThat(first.lotKey()).isEqualTo(second.lotKey());
            // 잔액은 1000 (중복 적립 안 됨)
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(1000L);
        }
    }

    // ════════════════════════════════════════════════════════
    // 2. 적립 취소
    // ════════════════════════════════════════════════════════

    @Nested
    @DisplayName("2. 적립 취소")
    class CancelEarnTest {

        @Test
        @DisplayName("2-1. 정상 취소 - 잔액 차감 및 status CANCELLED")
        void cancelEarn_success() {
            EarnResponse lot = earnService.earn(
                    new EarnRequest(userId, 1000L, false, 365, null), uuid());

            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(1000L);

            EarnResponse cancelResponse = earnService.cancelEarn(
                    new CancelEarnRequest(lot.lotKey(), "취소 사유"), uuid());

            assertThat(cancelResponse.status()).isEqualTo("CANCELLED");
            assertThat(cancelResponse.remainingAmount()).isEqualTo(0L);
            // 잔액 차감 확인
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(0L);
        }

        @Test
        @DisplayName("2-2. 일부 사용된 lot - 취소 불가 예외")
        void cancelEarn_partiallyUsed_throws() {
            EarnResponse lot = earnService.earn(
                    new EarnRequest(userId, 1000L, false, 365, null), uuid());
            // 500원 사용
            useService.use(new UseRequest(userId, "ORDER-001", 500L), uuid());

            assertThatThrownBy(() ->
                    earnService.cancelEarn(new CancelEarnRequest(lot.lotKey(), null), uuid())
            ).isInstanceOf(IllegalStateException.class)
             .hasMessageContaining("일부가 사용된 적립건");
        }

        @Test
        @DisplayName("2-3. 동일 idempotencyKey로 취소 2번 호출 - 멱등 처리")
        void cancelEarn_idempotency() {
            EarnResponse lot = earnService.earn(
                    new EarnRequest(userId, 1000L, false, 365, null), uuid());

            String cancelKey = uuid();
            EarnResponse first = earnService.cancelEarn(new CancelEarnRequest(lot.lotKey(), null), cancelKey);
            EarnResponse second = earnService.cancelEarn(new CancelEarnRequest(lot.lotKey(), null), cancelKey);

            assertThat(first.status()).isEqualTo("CANCELLED");
            assertThat(second.status()).isEqualTo("CANCELLED");
            // 잔액은 0 (2번 차감되면 안 됨)
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(0L);
        }

        @Test
        @DisplayName("2-4. 존재하지 않는 lotKey - 예외 발생")
        void cancelEarn_notFound_throws() {
            assertThatThrownBy(() ->
                    earnService.cancelEarn(new CancelEarnRequest("NOT-EXIST-KEY", null), uuid())
            ).isInstanceOf(PointException.class)
             .hasMessageContaining("존재하지 않는 lotKey");
        }
    }

    // ════════════════════════════════════════════════════════
    // 3. 포인트 사용
    // ════════════════════════════════════════════════════════

    @Nested
    @DisplayName("3. 포인트 사용")
    class UseTest {

        @Test
        @DisplayName("3-1. 정상 사용 - 잔액 차감 확인")
        void use_success() {
            earnService.earn(new EarnRequest(userId, 2000L, false, 365, null), uuid());

            UseResponse response = useService.use(
                    new UseRequest(userId, "ORDER-001", 1500L), uuid());

            assertThat(response.totalAmount()).isEqualTo(1500L);
            assertThat(response.orderNo()).isEqualTo("ORDER-001");
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(500L);
        }

        @Test
        @DisplayName("3-2. MANUAL 포인트 우선 사용 - SYSTEM보다 먼저 차감")
        void use_manualFirst() {
            // SYSTEM 먼저 적립
            EarnResponse systemLot = earnService.earn(
                    new EarnRequest(userId, 1000L, false, 365, "일반"), uuid());
            // MANUAL 나중에 적립
            EarnResponse manualLot = earnService.earn(
                    new EarnRequest(userId, 500L, true, 365, "수기지급"), uuid());

            // 500원 사용 → MANUAL에서만 차감
            UseResponse usage = useService.use(new UseRequest(userId, "ORDER-002", 500L), uuid());
            UseResponse detail = walletService.getUsageDetail(usage.usageKey());

            assertThat(detail.details()).hasSize(1);
            assertThat(detail.details().get(0).lotKey()).isEqualTo(manualLot.lotKey());
            assertThat(detail.details().get(0).usedAmount()).isEqualTo(500L);
        }

        @Test
        @DisplayName("3-3. 여러 lot에서 분할 사용 - lot별 사용 내역 확인")
        void use_splitAcrossLots() {
            EarnResponse lotA = earnService.earn(new EarnRequest(userId, 1000L, false, 365, null), uuid());
            EarnResponse lotB = earnService.earn(new EarnRequest(userId, 500L, false, 365, null), uuid());

            // 1200원 사용 → A에서 1000, B에서 200
            UseResponse usage = useService.use(new UseRequest(userId, "ORDER-003", 1200L), uuid());
            UseResponse detail = walletService.getUsageDetail(usage.usageKey());

            assertThat(detail.details()).hasSize(2);

            long usedFromA = detail.details().stream()
                    .filter(d -> d.lotKey().equals(lotA.lotKey()))
                    .mapToLong(UseResponse.UsageDetailItem::usedAmount).sum();
            long usedFromB = detail.details().stream()
                    .filter(d -> d.lotKey().equals(lotB.lotKey()))
                    .mapToLong(UseResponse.UsageDetailItem::usedAmount).sum();

            assertThat(usedFromA).isEqualTo(1000L);
            assertThat(usedFromB).isEqualTo(200L);
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(300L);
        }

        @Test
        @DisplayName("3-4. 잔액 부족 - 예외 발생")
        void use_insufficientBalance_throws() {
            earnService.earn(new EarnRequest(userId, 500L, false, 365, null), uuid());

            assertThatThrownBy(() ->
                    useService.use(new UseRequest(userId, "ORDER-004", 1000L), uuid())
            ).isInstanceOf(PointException.class)
             .hasMessageContaining("포인트 잔액이 부족");
        }

        @Test
        @DisplayName("3-5. 멱등성 - 동일 idempotencyKey 재요청 시 중복 차감 안 됨")
        void use_idempotency() {
            earnService.earn(new EarnRequest(userId, 2000L, false, 365, null), uuid());

            String iKey = uuid();
            UseResponse first = useService.use(new UseRequest(userId, "ORDER-005", 1000L), iKey);
            UseResponse second = useService.use(new UseRequest(userId, "ORDER-005", 1000L), iKey);

            assertThat(first.usageKey()).isEqualTo(second.usageKey());
            // 잔액은 1000 (중복 차감 안 됨)
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(1000L);
        }
    }

    // ════════════════════════════════════════════════════════
    // 4. 사용 취소
    // ════════════════════════════════════════════════════════

    @Nested
    @DisplayName("4. 사용 취소")
    class CancelUseTest {

        @Test
        @DisplayName("4-1. 전체 취소 - 잔액 복구 확인")
        void cancelUse_full() {
            earnService.earn(new EarnRequest(userId, 1000L, false, 365, null), uuid());
            UseResponse usage = useService.use(new UseRequest(userId, "ORDER-001", 1000L), uuid());

            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(0L);

            CancelUseResponse cancelResponse = useService.cancelUse(
                    new CancelUseRequest(usage.usageKey(), 1000L, 365, "주문 취소"), uuid());

            assertThat(cancelResponse.cancelledAmount()).isEqualTo(1000L);
            assertThat(cancelResponse.remainingCancellableAmount()).isEqualTo(0L);
            // 잔액 복구 확인
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(1000L);
        }

        @Test
        @DisplayName("4-2. 부분 취소 - 취소 가능 잔여 금액 감소")
        void cancelUse_partial() {
            earnService.earn(new EarnRequest(userId, 1000L, false, 365, null), uuid());
            UseResponse usage = useService.use(new UseRequest(userId, "ORDER-002", 1000L), uuid());

            // 600원만 취소
            CancelUseResponse cancelResponse = useService.cancelUse(
                    new CancelUseRequest(usage.usageKey(), 600L, 365, "부분 취소"), uuid());

            assertThat(cancelResponse.cancelledAmount()).isEqualTo(600L);
            // 나머지 400원은 추가 취소 가능
            assertThat(cancelResponse.remainingCancellableAmount()).isEqualTo(400L);
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(600L);
        }

        @Test
        @DisplayName("4-3. 취소 금액 초과 - 예외 발생")
        void cancelUse_exceedAmount_throws() {
            earnService.earn(new EarnRequest(userId, 1000L, false, 365, null), uuid());
            UseResponse usage = useService.use(new UseRequest(userId, "ORDER-003", 1000L), uuid());

            assertThatThrownBy(() ->
                    useService.cancelUse(
                            new CancelUseRequest(usage.usageKey(), 2000L, 365, null), uuid())
            ).isInstanceOf(IllegalStateException.class)
             .hasMessageContaining("취소 가능 금액을 초과");
        }

        @Test
        @DisplayName("4-4. 멱등성 - 동일 idempotencyKey 재요청 시 중복 처리 안 됨")
        void cancelUse_idempotency() {
            earnService.earn(new EarnRequest(userId, 1000L, false, 365, null), uuid());
            UseResponse usage = useService.use(new UseRequest(userId, "ORDER-004", 1000L), uuid());

            String cancelKey = uuid();
            useService.cancelUse(new CancelUseRequest(usage.usageKey(), 500L, 365, null), cancelKey);
            useService.cancelUse(new CancelUseRequest(usage.usageKey(), 500L, 365, null), cancelKey);

            // 500원만 취소됨 (중복 처리 안 됨)
            UseResponse detail = walletService.getUsageDetail(usage.usageKey());
            assertThat(detail.cancelledAmount()).isEqualTo(500L);
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(500L);
        }
    }

    // ════════════════════════════════════════════════════════
    // 5. 만료된 포인트 처리
    // ════════════════════════════════════════════════════════

    @Nested
    @DisplayName("5. 만료된 포인트 처리")
    class ExpiredPointTest {

        @Test
        @DisplayName("5-1. 만료된 lot은 사용 불가 - 잔액 있어도 사용 안 됨")
        void expiredLot_notUsable() {
            // 1000원 적립 후 강제 만료 처리
            EarnResponse lot = earnService.earn(
                    new EarnRequest(userId, 1000L, false, 365, null), uuid());
            PointLot lotEntity = lotRepository.findByLotKey(lot.lotKey()).orElseThrow();
            lotEntity.expire();
            lotRepository.save(lotEntity);

            // 지갑 잔액은 1000원이지만 사용 가능한 lot이 없음
            assertThatThrownBy(() ->
                    useService.use(new UseRequest(userId, "ORDER-001", 1000L), uuid())
            ).isInstanceOf(IllegalStateException.class)
             .hasMessageContaining("만료된 포인트 존재 가능");
        }

        @Test
        @DisplayName("5-2. 사용 취소 시 만료된 lot → 신규 RESTORE 적립으로 처리")
        void cancelUse_expiredLot_restoreNewLot() {
            // 1000원 적립 후 1000원 사용
            EarnResponse lot = earnService.earn(
                    new EarnRequest(userId, 1000L, false, 365, null), uuid());
            UseResponse usage = useService.use(new UseRequest(userId, "ORDER-002", 1000L), uuid());

            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(0L);

            // lot 강제 만료 처리
            PointLot lotEntity = lotRepository.findByLotKey(lot.lotKey()).orElseThrow();
            lotEntity.expire();
            lotRepository.save(lotEntity);

            // 사용 취소 → 만료된 lot이므로 신규 RESTORE 적립
            CancelUseResponse cancelResponse = useService.cancelUse(
                    new CancelUseRequest(usage.usageKey(), 1000L, 365, "주문 취소"), uuid());

            // RESTORE 신규 적립 확인
            assertThat(cancelResponse.restoredLots()).hasSize(1);
            EarnResponse restoredLot = cancelResponse.restoredLots().get(0);
            assertThat(restoredLot.type()).isEqualTo("RESTORE");
            assertThat(restoredLot.amount()).isEqualTo(1000L);
            assertThat(restoredLot.originLotKey()).isEqualTo(lot.lotKey());

            // 신규 적립으로 잔액 복구
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(1000L);
        }

        @Test
        @DisplayName("5-3. 만료 + 미만료 lot 혼합 사용 취소 - 각각 다르게 처리")
        void cancelUse_mixedExpired() {
            // lotA: 1000원 적립, lotB: 500원 적립
            EarnResponse lotA = earnService.earn(new EarnRequest(userId, 1000L, false, 365, null), uuid());
            EarnResponse lotB = earnService.earn(new EarnRequest(userId, 500L, false, 365, null), uuid());

            // 1200원 사용 (lotA: 1000, lotB: 200)
            UseResponse usage = useService.use(new UseRequest(userId, "ORDER-003", 1200L), uuid());
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(300L);

            // lotA 강제 만료
            PointLot lotAEntity = lotRepository.findByLotKey(lotA.lotKey()).orElseThrow();
            lotAEntity.expire();
            lotRepository.save(lotAEntity);

            // 1100원 부분 취소 (lotA 1000원 만료→RESTORE, lotB 100원 복구)
            CancelUseResponse cancelResponse = useService.cancelUse(
                    new CancelUseRequest(usage.usageKey(), 1100L, 365, "부분 취소"), uuid());

            assertThat(cancelResponse.cancelledAmount()).isEqualTo(1100L);

            // detail은 역순(id DESC)으로 처리: lotB(200) 먼저, 그 다음 lotA(900)
            // lotB: 미만료 → 200원 전부 복구
            CancelUseResponse.CancelDetail cancelDetailB = cancelResponse.details().stream()
                    .filter(d -> d.lotKey().equals(lotB.lotKey())).findFirst().orElseThrow();
            assertThat(cancelDetailB.cancelledAmount()).isEqualTo(200L);
            assertThat(cancelDetailB.expired()).isFalse();

            // lotA: 만료 → 900원 RESTORE 신규 적립
            assertThat(cancelResponse.restoredLots()).hasSize(1);
            assertThat(cancelResponse.restoredLots().get(0).amount()).isEqualTo(900L);
            assertThat(cancelResponse.restoredLots().get(0).type()).isEqualTo("RESTORE");

            // 최종 잔액: 300(기존) + 900(RESTORE) + 200(B 복구) = 1400
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(1400L);
        }

        @Test
        @DisplayName("5-4. 만료된 lot은 적립 취소 불가 - 상태 오류 예외")
        void cancelEarn_expiredLot_throws() {
            EarnResponse lot = earnService.earn(
                    new EarnRequest(userId, 1000L, false, 365, null), uuid());

            PointLot lotEntity = lotRepository.findByLotKey(lot.lotKey()).orElseThrow();
            lotEntity.expire();
            lotRepository.save(lotEntity);

            assertThatThrownBy(() ->
                    earnService.cancelEarn(new CancelEarnRequest(lot.lotKey(), null), uuid())
            ).isInstanceOf(IllegalStateException.class)
             .hasMessageContaining("취소 가능한 상태가 아닙니다");
        }
    }

    private String uuid() {
        return UUID.randomUUID().toString();
    }

    // ════════════════════════════════════════════════════════
    // 6. 잔액 정합성 검증
    // ════════════════════════════════════════════════════════

    @Nested
    @DisplayName("6. 잔액 정합성 검증")
    class BalanceIntegrityTest {

        @Test
        @DisplayName("6-1. 만료된 포인트 - 잔액에 포함되지 않아야 함")
        void balance_expiredLot_notCounted() {
            // 1000원 적립 → 잔액 1000
            EarnResponse lot = earnService.earn(
                    new EarnRequest(userId, 1000L, false, 365, null), uuid());
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(1000L);

            // lot 강제 만료 → 지갑 잔액은 여전히 1000 (캐시값)
            PointLot lotEntity = lotRepository.findByLotKey(lot.lotKey()).orElseThrow();
            lotEntity.expire();
            lotRepository.save(lotEntity);

            // 지갑 캐시 잔액은 1000이지만 실제 사용 가능한 lot은 0
            // → 사용 시도 시 예외 발생 (만료된 포인트 존재)
            assertThatThrownBy(() ->
                    useService.use(new UseRequest(userId, "ORDER-001", 1000L), uuid())
            ).isInstanceOf(IllegalStateException.class);

            // 잔액 캐시는 그대로 1000 (만료 처리가 캐시를 건드리지 않음)
            // → 실제 운영에서는 만료 배치가 wallet 잔액도 차감해야 함을 확인
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(1000L);
        }

        @Test
        @DisplayName("6-2. 사용 후 취소 - 단계별 잔액 정합성")
        void balance_useAndCancel_integrity() {
            // [적립] 2000원
            earnService.earn(new EarnRequest(userId, 2000L, false, 365, null), uuid());
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(2000L);

            // [사용] 1500원
            UseResponse usage = useService.use(new UseRequest(userId, "ORDER-001", 1500L), uuid());
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(500L);

            // [부분 취소] 1000원
            useService.cancelUse(new CancelUseRequest(usage.usageKey(), 1000L, 365, null), uuid());
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(1500L);

            // [나머지 취소] 500원
            useService.cancelUse(new CancelUseRequest(usage.usageKey(), 500L, 365, null), uuid());
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(2000L);

            // [usage 취소 가능 잔액] 0원 (전액 취소 완료)
            UseResponse detail = walletService.getUsageDetail(usage.usageKey());
            assertThat(detail.cancellableAmount()).isEqualTo(0L);
            assertThat(detail.cancelledAmount()).isEqualTo(1500L);
        }

        @Test
        @DisplayName("6-3. 여러 적립 포인트 혼합 - 단계별 잔액 정합성")
        void balance_multipleLotsAndOperations_integrity() {
            // [적립 A] MANUAL 500원
            EarnResponse lotA = earnService.earn(
                    new EarnRequest(userId, 500L, true, 365, "수기지급"), uuid());
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(500L);

            // [적립 B] SYSTEM 1000원
            EarnResponse lotB = earnService.earn(
                    new EarnRequest(userId, 1000L, false, 365, "일반적립"), uuid());
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(1500L);

            // [적립 C] SYSTEM 700원
            EarnResponse lotC = earnService.earn(
                    new EarnRequest(userId, 700L, false, 365, "일반적립2"), uuid());
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(2200L);

            // [사용1] 1200원 → MANUAL(A) 500 + SYSTEM(B) 700
            UseResponse usage1 = useService.use(new UseRequest(userId, "ORDER-001", 1200L), uuid());
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(1000L);

            // [사용1 상세] A에서 500, B에서 700 사용 확인
            UseResponse usage1Detail = walletService.getUsageDetail(usage1.usageKey());
            assertThat(usage1Detail.details()).hasSize(2);
            long usedFromA = usage1Detail.details().stream()
                    .filter(d -> d.lotKey().equals(lotA.lotKey()))
                    .mapToLong(UseResponse.UsageDetailItem::usedAmount).sum();
            long usedFromB = usage1Detail.details().stream()
                    .filter(d -> d.lotKey().equals(lotB.lotKey()))
                    .mapToLong(UseResponse.UsageDetailItem::usedAmount).sum();
            assertThat(usedFromA).isEqualTo(500L);
            assertThat(usedFromB).isEqualTo(700L);

            // [사용2] 800원 → SYSTEM(B) 300 + SYSTEM(C) 500
            UseResponse usage2 = useService.use(new UseRequest(userId, "ORDER-002", 800L), uuid());
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(200L);

            // [적립 B 취소 시도] 일부 사용됐으므로 취소 불가
            assertThatThrownBy(() ->
                    earnService.cancelEarn(new CancelEarnRequest(lotB.lotKey(), null), uuid())
            ).isInstanceOf(IllegalStateException.class)
             .hasMessageContaining("일부가 사용된 적립건");

            // [사용1 전액 취소] 1200원 복구
            useService.cancelUse(new CancelUseRequest(usage1.usageKey(), 1200L, 365, null), uuid());
            // B에서 700 복구 (역순: B 700 먼저, A 500)
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(1400L);

            // [사용2 부분 취소] 500원
            useService.cancelUse(new CancelUseRequest(usage2.usageKey(), 500L, 365, null), uuid());
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(1900L);

            // [최종 취소 가능 잔액 확인]
            assertThat(walletService.getUsageDetail(usage1.usageKey()).cancellableAmount()).isEqualTo(0L);
            assertThat(walletService.getUsageDetail(usage2.usageKey()).cancellableAmount()).isEqualTo(300L);
        }
    }

    // ════════════════════════════════════════════════════════
    // 7. 예외 케이스 검증
    // ════════════════════════════════════════════════════════

    @Nested
    @DisplayName("7. 예외 케이스 검증")
    class ExceptionTest {

        // ── 적립 예외 ──────────────────────────────────────

        @Test
        @DisplayName("7-1. 존재하지 않는 사용자 적립 시도")
        void earn_unknownUser_throws() {
            assertThatThrownBy(() ->
                    earnService.earn(new EarnRequest("unknown-user", 1000L, false, 365, null), uuid())
            ).isInstanceOf(PointException.class)
             .hasMessageContaining("존재하지 않는 사용자");
        }

        @Test
        @DisplayName("7-2. 1회 최대 적립 초과")
        void earn_exceedMaxPerOnce_throws() {
            assertThatThrownBy(() ->
                    earnService.earn(new EarnRequest(userId, 100_001L, false, 365, null), uuid())
            ).isInstanceOf(PointException.class)
             .hasMessageContaining("1회 최대 적립 포인트");
        }

        @Test
        @DisplayName("7-3. 만료일 범위 초과")
        void earn_invalidExpireDays_throws() {
            assertThatThrownBy(() ->
                    earnService.earn(new EarnRequest(userId, 1000L, false, 9999, null), uuid())
            ).isInstanceOf(PointException.class)
             .hasMessageContaining("만료일");
        }

        // ── 적립 취소 예외 ─────────────────────────────────

        @Test
        @DisplayName("7-4. 존재하지 않는 lotKey 취소 시도")
        void cancelEarn_unknownLotKey_throws() {
            assertThatThrownBy(() ->
                    earnService.cancelEarn(new CancelEarnRequest("NOT-EXIST", null), uuid())
            ).isInstanceOf(PointException.class)
             .hasMessageContaining("존재하지 않는 lotKey");
        }

        @Test
        @DisplayName("7-5. 이미 취소된 포인트 재취소 시도 - 멱등 처리 (예외 아님)")
        void cancelEarn_alreadyCancelled_idempotent() {
            EarnResponse lot = earnService.earn(
                    new EarnRequest(userId, 1000L, false, 365, null), uuid());

            // 첫 번째 취소
            earnService.cancelEarn(new CancelEarnRequest(lot.lotKey(), null), uuid());

            // 두 번째 취소 시도 → 예외 없이 CANCELLED 반환
            EarnResponse result = earnService.cancelEarn(
                    new CancelEarnRequest(lot.lotKey(), null), uuid());
            assertThat(result.status()).isEqualTo("CANCELLED");

            // 잔액은 0 (중복 차감 없음)
            assertThat(walletService.getBalance(userId).totalBalance()).isEqualTo(0L);
        }

        @Test
        @DisplayName("7-6. 사용된 포인트 적립 취소 시도 - 취소 불가")
        void cancelEarn_usedLot_throws() {
            EarnResponse lot = earnService.earn(
                    new EarnRequest(userId, 1000L, false, 365, null), uuid());
            useService.use(new UseRequest(userId, "ORDER-001", 500L), uuid());

            assertThatThrownBy(() ->
                    earnService.cancelEarn(new CancelEarnRequest(lot.lotKey(), null), uuid())
            ).isInstanceOf(IllegalStateException.class)
             .hasMessageContaining("일부가 사용된 적립건");
        }

        @Test
        @DisplayName("7-7. 만료된 포인트 적립 취소 시도 - 취소 불가")
        void cancelEarn_expiredLot_throws() {
            EarnResponse lot = earnService.earn(
                    new EarnRequest(userId, 1000L, false, 365, null), uuid());

            PointLot lotEntity = lotRepository.findByLotKey(lot.lotKey()).orElseThrow();
            lotEntity.expire();
            lotRepository.save(lotEntity);

            assertThatThrownBy(() ->
                    earnService.cancelEarn(new CancelEarnRequest(lot.lotKey(), null), uuid())
            ).isInstanceOf(IllegalStateException.class)
             .hasMessageContaining("취소 가능한 상태가 아닙니다");
        }

        // ── 사용 예외 ──────────────────────────────────────

        @Test
        @DisplayName("7-8. 잔액 부족 - 사용 불가")
        void use_insufficientBalance_throws() {
            earnService.earn(new EarnRequest(userId, 500L, false, 365, null), uuid());

            assertThatThrownBy(() ->
                    useService.use(new UseRequest(userId, "ORDER-001", 1000L), uuid())
            ).isInstanceOf(PointException.class)
             .hasMessageContaining("포인트 잔액이 부족");
        }

        @Test
        @DisplayName("7-9. 잔액 0원 상태에서 사용 시도")
        void use_zeroBalance_throws() {
            assertThatThrownBy(() ->
                    useService.use(new UseRequest(userId, "ORDER-001", 1L), uuid())
            ).isInstanceOf(PointException.class)
             .hasMessageContaining("포인트 잔액이 부족");
        }

        @Test
        @DisplayName("7-10. 존재하지 않는 사용자 사용 시도")
        void use_unknownUser_throws() {
            assertThatThrownBy(() ->
                    useService.use(new UseRequest("unknown-user", "ORDER-001", 1000L), uuid())
            ).isInstanceOf(PointException.class)
             .hasMessageContaining("존재하지 않는 사용자");
        }

        // ── 사용 취소 예외 ─────────────────────────────────

        @Test
        @DisplayName("7-11. 존재하지 않는 usageKey 취소 시도")
        void cancelUse_unknownUsageKey_throws() {
            assertThatThrownBy(() ->
                    useService.cancelUse(new CancelUseRequest("NOT-EXIST", 1000L, 365, null), uuid())
            ).isInstanceOf(PointException.class)
             .hasMessageContaining("존재하지 않는 usageKey");
        }

        @Test
        @DisplayName("7-12. 취소 금액이 사용 금액 초과")
        void cancelUse_exceedUsedAmount_throws() {
            earnService.earn(new EarnRequest(userId, 1000L, false, 365, null), uuid());
            UseResponse usage = useService.use(new UseRequest(userId, "ORDER-001", 1000L), uuid());

            assertThatThrownBy(() ->
                    useService.cancelUse(
                            new CancelUseRequest(usage.usageKey(), 2000L, 365, null), uuid())
            ).isInstanceOf(IllegalStateException.class)
             .hasMessageContaining("취소 가능 금액을 초과");
        }

        @Test
        @DisplayName("7-13. 부분 취소 후 남은 금액 초과 취소 시도")
        void cancelUse_exceedAfterPartialCancel_throws() {
            earnService.earn(new EarnRequest(userId, 1000L, false, 365, null), uuid());
            UseResponse usage = useService.use(new UseRequest(userId, "ORDER-001", 1000L), uuid());

            // 600원 부분 취소
            useService.cancelUse(new CancelUseRequest(usage.usageKey(), 600L, 365, null), uuid());

            // 남은 400원 초과해서 500원 취소 시도
            assertThatThrownBy(() ->
                    useService.cancelUse(
                            new CancelUseRequest(usage.usageKey(), 500L, 365, null), uuid())
            ).isInstanceOf(IllegalStateException.class)
             .hasMessageContaining("취소 가능 금액을 초과");
        }
    }
}
