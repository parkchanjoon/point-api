package com.example.point.service;

import com.example.point.common.LotKeyGenerator;
import com.example.point.config.PointProperties;
import com.example.point.domain.entity.PointLot;
import com.example.point.domain.entity.PointUsage;
import com.example.point.domain.entity.PointUsageDetail;
import com.example.point.domain.entity.PointWallet;
import com.example.point.domain.repository.PointLotRepository;
import com.example.point.domain.repository.PointUsageDetailRepository;
import com.example.point.domain.repository.PointUsageRepository;
import com.example.point.domain.repository.PointWalletRepository;
import com.example.point.dto.request.CancelUseRequest;
import com.example.point.dto.request.UseRequest;
import com.example.point.dto.response.CancelUseResponse;
import com.example.point.dto.response.EarnResponse;
import com.example.point.dto.response.UseResponse;
import com.example.point.exception.PointException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class UseService {

    private final PointWalletRepository walletRepository;
    private final PointLotRepository lotRepository;
    private final PointUsageRepository usageRepository;
    private final PointUsageDetailRepository detailRepository;
    private final LotKeyGenerator keyGenerator;
    private final EarnService earnService;
    private final PointProperties props;

    // ────────────────────────────────────────────
    // 포인트 사용
    // ────────────────────────────────────────────

    @Transactional
    public UseResponse use(UseRequest request, String idempotencyKey) {
        // 1. 멱등성 체크
        return usageRepository.findByIdempotencyKey(idempotencyKey)
                .map(existing -> {
                    log.info("[use] 멱등 요청 감지. idempotencyKey={}", idempotencyKey);
                    return UseResponse.from(existing);
                })
                .orElseGet(() -> doUse(request, idempotencyKey));
    }

    private UseResponse doUse(UseRequest request, String idempotencyKey) {
        long requestedAmount = request.amount();

        // 2. Pessimistic Lock으로 지갑 조회
        PointWallet wallet = walletRepository.findByUserIdWithLock(request.userId())
                .orElseThrow(() -> new PointException("존재하지 않는 사용자입니다: " + request.userId(), HttpStatus.NOT_FOUND));

        // 3. 잔액 검증
        if (wallet.getTotalBalance() < requestedAmount) {
            throw new PointException(
                    String.format("포인트 잔액이 부족합니다. 현재잔액=%d, 요청=%d",
                            wallet.getTotalBalance(), requestedAmount),
                    HttpStatus.CONFLICT);
        }

        // 4. 사용 우선순위 lot 조회: MANUAL 우선, 만료일 임박 순
        List<PointLot> usableLots = lotRepository.findUsableLotsByPriority(request.userId());

        // 5. usage 생성
        String usageKey = keyGenerator.generateUsageKey();
        PointUsage usage = PointUsage.create(usageKey, request.userId(), request.orderNo(), requestedAmount, idempotencyKey);
        usageRepository.save(usage);

        // 6. lot에서 순서대로 차감 + detail 기록
        long remaining = requestedAmount;
        for (PointLot lot : usableLots) {
            if (remaining <= 0) break;

            long toUse = Math.min(lot.getRemainingAmount(), remaining);
            lot.use(toUse);

            PointUsageDetail detail = PointUsageDetail.create(usage, lot.getLotKey(), toUse);
            usage.addDetail(detail);  // usage 객체에 직접 추가

            remaining -= toUse;
            log.info("[use] lot차감. lotKey={}, toUse={}, lotRemaining={}", lot.getLotKey(), toUse, lot.getRemainingAmount());
        }

        if (remaining > 0) {
            throw new IllegalStateException("사용 가능한 포인트가 충분하지 않습니다. (만료된 포인트 존재 가능)");
        }

        // 7. 지갑 잔액 차감
        wallet.decrease(requestedAmount);

        log.info("[use] 사용 완료. userId={}, usageKey={}, orderNo={}, amount={}",
                request.userId(), usageKey, request.orderNo(), requestedAmount);

        return UseResponse.from(usage);
    }

    // ────────────────────────────────────────────
    // 포인트 사용 취소 (전체 / 부분)
    // ────────────────────────────────────────────

    @Transactional
    public CancelUseResponse cancelUse(CancelUseRequest request, String idempotencyKey) {
        long cancelAmount = request.cancelAmount();

        // 1. 멱등성 체크 - 동일 키로 이미 처리된 취소가 있으면 그대로 반환
        Optional<PointUsage> existingUsage = usageRepository.findByCancelIdempotencyKey(idempotencyKey);
        if (existingUsage.isPresent()) {
            log.info("[cancelUse] 멱등 요청 감지. idempotencyKey={}", idempotencyKey);
            PointUsage existing = existingUsage.get();

            // 전체 detail 조회 (취소 완료된 것도 포함)
            List<PointUsageDetail> details = detailRepository.findAllDetailsByUsageKey(existing.getUsageKey());
            List<CancelUseResponse.CancelDetail> cancelDetails = details.stream()
                    .map(d -> new CancelUseResponse.CancelDetail(d.getLotKey(), d.getCancelledAmount(), false))
                    .toList();

            return new CancelUseResponse(
                    existing.getUsageKey(),
                    cancelAmount,
                    existing.getCancellableAmount(),
                    cancelDetails,
                    List.of()
            );
        }

        // 2. usage 조회 (detail 포함)
        PointUsage usage = usageRepository.findByUsageKeyWithDetails(request.usageKey())
                .orElseThrow(() -> new PointException("존재하지 않는 usageKey입니다: " + request.usageKey(), HttpStatus.NOT_FOUND));

        // 3. 취소 가능 금액 검증 및 cancelIdempotencyKey 저장
        usage.cancel(cancelAmount, idempotencyKey);

        // 4. 취소 가능한 detail 목록 (역순: 마지막 사용 lot부터)
        List<PointUsageDetail> cancellableDetails = detailRepository.findCancellableDetailsByUsageKey(request.usageKey());

        // 4. detail 순서대로 취소 처리
        List<CancelUseResponse.CancelDetail> cancelDetails = new ArrayList<>();
        List<EarnResponse> restoredLots = new ArrayList<>();

        int expireDays = (request.restoreExpireDays() != null)
                ? request.restoreExpireDays()
                : props.getDefaultExpireDays();

        long remaining = cancelAmount;
        for (PointUsageDetail detail : cancellableDetails) {
            if (remaining <= 0) break;

            long toCancel = Math.min(detail.getCancellableAmount(), remaining);
            detail.cancel(toCancel);

            // lot 조회
            PointLot lot = lotRepository.findByLotKey(detail.getLotKey())
                    .orElseThrow(() -> new IllegalStateException("lot 조회 실패. lotKey=" + detail.getLotKey()));

            boolean expired = lot.isExpired();

            if (expired) {
                // 5a. 만료된 lot → 신규 적립 (RESTORE 타입)
                PointLot restoredLot = earnService.createRestoreLot(
                        usage.getUserId(), toCancel, expireDays, lot.getLotKey());
                restoredLots.add(EarnResponse.from(restoredLot));
                log.info("[cancelUse] 만료 포인트 신규적립. lotKey={}, restoreLotKey={}, amount={}",
                        lot.getLotKey(), restoredLot.getLotKey(), toCancel);
            } else {
                // 5b. 미만료 lot → remaining 복구
                lot.restore(toCancel);

                // 지갑 잔액 복구
                walletRepository.findByUserIdWithLock(usage.getUserId())
                        .ifPresent(w -> w.increase(toCancel));
                log.info("[cancelUse] 포인트 복구. lotKey={}, amount={}", lot.getLotKey(), toCancel);
            }

            cancelDetails.add(new CancelUseResponse.CancelDetail(lot.getLotKey(), toCancel, expired));
            remaining -= toCancel;
        }

        log.info("[cancelUse] 사용취소 완료. usageKey={}, cancelAmount={}", request.usageKey(), cancelAmount);

        return new CancelUseResponse(
                usage.getUsageKey(),
                cancelAmount,
                usage.getCancellableAmount(),
                cancelDetails,
                restoredLots
        );
    }
}
