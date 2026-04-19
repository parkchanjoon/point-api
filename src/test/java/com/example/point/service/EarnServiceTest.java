package com.example.point.service;

import com.example.point.common.LotKeyGenerator;
import com.example.point.config.PointProperties;
import com.example.point.domain.entity.PointLot;
import com.example.point.domain.entity.PointWallet;
import com.example.point.domain.repository.PointLotRepository;
import com.example.point.domain.repository.PointWalletRepository;
import com.example.point.dto.request.CancelEarnRequest;
import com.example.point.dto.request.EarnRequest;
import com.example.point.dto.response.EarnResponse;
import com.example.point.exception.PointException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("EarnService 단위 테스트")
class EarnServiceTest {

    @Mock PointWalletRepository walletRepository;
    @Mock PointLotRepository lotRepository;
    @Mock LotKeyGenerator keyGenerator;
    @Mock PointProperties props;

    @InjectMocks EarnService earnService;

    private PointWallet wallet;

    @BeforeEach
    void setUp() {
        wallet = PointWallet.create("user1");
        lenient().when(props.getMaxEarnPerOnce()).thenReturn(100_000L);
        lenient().when(props.getMaxBalancePerUser()).thenReturn(1_000_000L);
        lenient().when(props.getDefaultExpireDays()).thenReturn(365);
        lenient().when(props.getMinExpireDays()).thenReturn(1);
        lenient().when(props.getMaxExpireDays()).thenReturn(1824);
        lenient().when(keyGenerator.generate()).thenReturn("TESTLOTKEY01");
    }

    @Nested
    @DisplayName("적립")
    class Earn {

        @Test
        @DisplayName("정상 적립 - 지갑 잔액 증가, lot 생성")
        void earn_success() {
            EarnRequest request = new EarnRequest("user1", 1000L, false, null, "테스트");
            String iKey = "ikey-001";

            when(lotRepository.findByIdempotencyKey(iKey)).thenReturn(Optional.empty());
            when(walletRepository.findByUserIdWithLock("user1")).thenReturn(Optional.of(wallet));
            when(lotRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            EarnResponse response = earnService.earn(request, iKey);

            assertThat(response.amount()).isEqualTo(1000L);
            assertThat(response.type()).isEqualTo("SYSTEM");
            assertThat(wallet.getTotalBalance()).isEqualTo(1000L);
        }

        @Test
        @DisplayName("수기 지급 - type이 MANUAL")
        void earn_manual() {
            EarnRequest request = new EarnRequest("user1", 500L, true, null, "수기지급");
            when(lotRepository.findByIdempotencyKey(anyString())).thenReturn(Optional.empty());
            when(walletRepository.findByUserIdWithLock("user1")).thenReturn(Optional.of(wallet));
            when(lotRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            EarnResponse response = earnService.earn(request, "ikey-002");

            assertThat(response.type()).isEqualTo("MANUAL");
        }

        @Test
        @DisplayName("1회 최대 초과 - 예외")
        void earn_exceedMaxPerOnce() {
            EarnRequest request = new EarnRequest("user1", 100_001L, false, null, null);
            when(lotRepository.findByIdempotencyKey(anyString())).thenReturn(Optional.empty());

            assertThatThrownBy(() -> earnService.earn(request, "ikey-003"))
                    .isInstanceOf(PointException.class)
                    .hasMessageContaining("1회 최대 적립 포인트");
        }

        @Test
        @DisplayName("만료일 범위 초과 - 예외")
        void earn_invalidExpireDays() {
            EarnRequest request = new EarnRequest("user1", 1000L, false, 9999, null);
            when(lotRepository.findByIdempotencyKey(anyString())).thenReturn(Optional.empty());

            assertThatThrownBy(() -> earnService.earn(request, "ikey-004"))
                    .isInstanceOf(PointException.class)
                    .hasMessageContaining("만료일");
        }

        @Test
        @DisplayName("멱등성 - 동일 키 재요청 시 기존 결과 반환")
        void earn_idempotent() {
            PointLot existing = PointLot.create("KEY01", "user1", PointLot.LotType.SYSTEM,
                    1000L, LocalDateTime.now().plusDays(365), "ikey-005");
            when(lotRepository.findByIdempotencyKey("ikey-005")).thenReturn(Optional.of(existing));

            EarnResponse response = earnService.earn(
                    new EarnRequest("user1", 1000L, false, null, null), "ikey-005");

            assertThat(response.lotKey()).isEqualTo("KEY01");
            verify(walletRepository, never()).findByUserIdWithLock(anyString());
        }

        @Test
        @DisplayName("최대 보유 포인트 초과 - 예외")
        void earn_exceedMaxBalance() {
            // 이미 999_500 보유 중
            for (int i = 0; i < 999; i++) wallet.increase(1000L);
            wallet.increase(500L); // 총 999_500

            EarnRequest request = new EarnRequest("user1", 1000L, false, null, null);
            when(lotRepository.findByIdempotencyKey(anyString())).thenReturn(Optional.empty());
            when(walletRepository.findByUserIdWithLock("user1")).thenReturn(Optional.of(wallet));

            assertThatThrownBy(() -> earnService.earn(request, "ikey-006"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("최대 보유 포인트");
        }
    }

    @Nested
    @DisplayName("적립 취소")
    class CancelEarn {

        @Test
        @DisplayName("정상 취소 - 미사용 lot 취소")
        void cancelEarn_success() {
            PointLot lot = PointLot.create("KEY-A", "user1", PointLot.LotType.SYSTEM,
                    1000L, LocalDateTime.now().plusDays(365), "ikey-c1");
            wallet.increase(1000L);

            when(lotRepository.findByCancelIdempotencyKey("cikey-1")).thenReturn(Optional.empty());
            when(lotRepository.findByLotKeyWithLock("KEY-A")).thenReturn(Optional.of(lot));
            when(walletRepository.findByUserIdWithLock("user1")).thenReturn(Optional.of(wallet));

            EarnResponse response = earnService.cancelEarn(new CancelEarnRequest("KEY-A", "취소"), "cikey-1");

            assertThat(response.status()).isEqualTo("CANCELLED");
            assertThat(wallet.getTotalBalance()).isEqualTo(0L);
        }

        @Test
        @DisplayName("일부 사용된 lot - 취소 불가 예외")
        void cancelEarn_partiallyUsed() {
            PointLot lot = PointLot.create("KEY-B", "user1", PointLot.LotType.SYSTEM,
                    1000L, LocalDateTime.now().plusDays(365), "ikey-c2");
            lot.use(500L);

            when(lotRepository.findByCancelIdempotencyKey("cikey-2")).thenReturn(Optional.empty());
            when(lotRepository.findByLotKeyWithLock("KEY-B")).thenReturn(Optional.of(lot));

            assertThatThrownBy(() -> earnService.cancelEarn(new CancelEarnRequest("KEY-B", null), "cikey-2"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("일부가 사용된 적립건");
        }

        @Test
        @DisplayName("이미 취소된 lot - 멱등 처리")
        void cancelEarn_alreadyCancelled() {
            PointLot lot = PointLot.create("KEY-C", "user1", PointLot.LotType.SYSTEM,
                    1000L, LocalDateTime.now().plusDays(365), "ikey-c3");
            lot.cancel("test-cancel-key");

            when(lotRepository.findByCancelIdempotencyKey("cikey-3")).thenReturn(Optional.of(lot));

            EarnResponse response = earnService.cancelEarn(new CancelEarnRequest("KEY-C", null), "cikey-3");

            assertThat(response.status()).isEqualTo("CANCELLED");
            verify(walletRepository, never()).findByUserIdWithLock(anyString());
        }
    }
}
