package com.example.point.service;

import com.example.point.common.LotKeyGenerator;
import com.example.point.config.PointProperties;
import com.example.point.domain.entity.PointLot;
import com.example.point.domain.entity.PointLot.LotType;
import com.example.point.domain.entity.PointWallet;
import com.example.point.domain.repository.PointLotRepository;
import com.example.point.domain.repository.PointWalletRepository;
import com.example.point.dto.request.CancelEarnRequest;
import com.example.point.dto.request.EarnRequest;
import com.example.point.dto.response.EarnResponse;
import com.example.point.exception.PointException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Slf4j
@Service
@RequiredArgsConstructor
public class EarnService {

    private final PointWalletRepository walletRepository;
    private final PointLotRepository lotRepository;
    private final LotKeyGenerator keyGenerator;
    private final PointProperties props;

    // ────────────────────────────────────────────
    // 적립
    // ────────────────────────────────────────────

    @Transactional
    public EarnResponse earn(EarnRequest request, String idempotencyKey) {
        // 1. 멱등성 체크
        return lotRepository.findByIdempotencyKey(idempotencyKey)
                .map(existing -> {
                    log.info("[earn] 멱등 요청 감지. idempotencyKey={}", idempotencyKey);
                    return EarnResponse.from(existing);
                })
                .orElseGet(() -> doEarn(request, idempotencyKey));
    }

    private EarnResponse doEarn(EarnRequest request, String idempotencyKey) {
        long amount = request.amount();

        // 2. 1회 최대 적립 금액 검증
        if (amount > props.getMaxEarnPerOnce()) {
            throw new PointException(
                    String.format("1회 최대 적립 포인트를 초과했습니다. 최대 %d포인트까지 적립 가능합니다. (요청값: %d포인트)",
                            props.getMaxEarnPerOnce(), amount));
        }

        // 3. 만료일 검증 (지갑 조회 전에 먼저 검증)
        int expireDays = resolveExpireDays(request.expireDays());

        // 4. Pessimistic Lock으로 지갑 조회
        PointWallet wallet = walletRepository.findByUserIdWithLock(request.userId())
                .orElseThrow(() -> new PointException("존재하지 않는 사용자입니다: " + request.userId(), HttpStatus.NOT_FOUND));

        // 5. 최대 보유 포인트 검증
        wallet.validateBalance(props.getMaxBalancePerUser(), amount);

        // 6. 적립 lot 생성
        LotType lotType = request.manual() ? LotType.MANUAL : LotType.SYSTEM;
        LocalDateTime expiredAt = LocalDateTime.now().plusDays(expireDays);
        String lotKey = keyGenerator.generate();

        PointLot lot = PointLot.create(lotKey, request.userId(), lotType, amount, expiredAt, idempotencyKey);
        lotRepository.save(lot);

        // 7. 지갑 잔액 증가
        wallet.increase(amount);

        log.info("[earn] 적립 완료. userId={}, lotKey={}, amount={}, type={}", request.userId(), lotKey, amount, lotType);
        return EarnResponse.from(lot);
    }

    // ────────────────────────────────────────────
    // 적립 취소
    // ────────────────────────────────────────────

    @Transactional
    public EarnResponse cancelEarn(CancelEarnRequest request, String idempotencyKey) {
        // 1. 멱등성 체크 - 동일 키로 이미 처리된 취소가 있으면 그대로 반환
        return lotRepository.findByCancelIdempotencyKey(idempotencyKey)
                .map(existing -> {
                    log.info("[cancelEarn] 멱등 요청 감지. idempotencyKey={}", idempotencyKey);
                    return EarnResponse.from(existing);
                })
                .orElseGet(() -> doCancelEarn(request, idempotencyKey));
    }

    private EarnResponse doCancelEarn(CancelEarnRequest request, String idempotencyKey) {
        // 2. Pessimistic Lock으로 lot 조회 (동시 취소 방지)
        PointLot lot = lotRepository.findByLotKeyWithLock(request.lotKey())
                .orElseThrow(() -> new PointException("존재하지 않는 lotKey입니다: " + request.lotKey(), HttpStatus.NOT_FOUND));

        // 3. 이미 취소된 경우 (상태 기반 방어 코드)
        if (lot.getStatus() == PointLot.LotStatus.CANCELLED) {
            log.info("[cancelEarn] 이미 취소된 lot. lotKey={}", request.lotKey());
            return EarnResponse.from(lot);
        }

        // 4. 취소 가능 여부 검증 및 취소 처리 (cancelIdempotencyKey 저장)
        lot.cancel(idempotencyKey);

        // 5. 지갑 잔액 차감
        PointWallet wallet = walletRepository.findByUserIdWithLock(lot.getUserId())
                .orElseThrow(() -> new PointException("지갑을 찾을 수 없습니다.", HttpStatus.NOT_FOUND));
        wallet.decrease(lot.getOriginalAmount());

        log.info("[cancelEarn] 적립취소 완료. lotKey={}, amount={}", lot.getLotKey(), lot.getOriginalAmount());
        return EarnResponse.from(lot);
    }

    // ────────────────────────────────────────────
    // 내부 사용: 신규 적립 (사용취소 시 만료 복구용)
    // ────────────────────────────────────────────

    @Transactional
    public PointLot createRestoreLot(String userId, long amount, int expireDays, String originLotKey) {
        LocalDateTime expiredAt = LocalDateTime.now().plusDays(expireDays);
        String lotKey = keyGenerator.generate();

        PointLot lot = PointLot.createRestore(lotKey, userId, amount, expiredAt, originLotKey);
        lotRepository.save(lot);

        PointWallet wallet = walletRepository.findByUserIdWithLock(userId)
                .orElseThrow(() -> new PointException("지갑을 찾을 수 없습니다.", HttpStatus.NOT_FOUND));
        wallet.increase(amount);

        log.info("[restore] 만료 포인트 신규적립. userId={}, newLotKey={}, originLotKey={}, amount={}",
                userId, lotKey, originLotKey, amount);
        return lot;
    }

    // ────────────────────────────────────────────
    // 만료일 결정
    // ────────────────────────────────────────────

    private int resolveExpireDays(Integer requested) {
        int days = (requested == null) ? props.getDefaultExpireDays() : requested;
        if (days < props.getMinExpireDays() || days > props.getMaxExpireDays()) {
            throw new PointException(
                    String.format("만료일은 %d일 이상 %d일 이하여야 합니다. 요청=%d",
                            props.getMinExpireDays(), props.getMaxExpireDays(), days));
        }
        return days;
    }
}
