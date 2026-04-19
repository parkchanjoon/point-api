package com.example.point.controller;

import com.example.point.dto.request.CancelEarnRequest;
import com.example.point.dto.request.CancelUseRequest;
import com.example.point.dto.request.EarnRequest;
import com.example.point.dto.request.UseRequest;
import com.example.point.dto.response.*;
import com.example.point.service.EarnService;
import com.example.point.service.UseService;
import com.example.point.service.WalletService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Point API", description = "무료포인트 시스템 API")
@RestController
@RequestMapping("/api/v1/points")
@RequiredArgsConstructor
public class PointController {

    private final EarnService earnService;
    private final UseService useService;
    private final WalletService walletService;

    // ─── 지갑 ───────────────────────────────────────────────

    @Operation(summary = "사용자 지갑 생성")
    @PostMapping("/wallets/{userId}")
    public ResponseEntity<ApiResponse<BalanceResponse>> createWallet(@PathVariable String userId) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(walletService.createWallet(userId)));
    }

    @Operation(summary = "잔액 조회")
    @GetMapping("/wallets/{userId}/balance")
    public ResponseEntity<ApiResponse<BalanceResponse>> getBalance(@PathVariable String userId) {
        return ResponseEntity.ok(ApiResponse.ok(walletService.getBalance(userId)));
    }

    @Operation(summary = "적립 내역 조회 (lot 목록)")
    @GetMapping("/wallets/{userId}/lots")
    public ResponseEntity<ApiResponse<Page<EarnResponse>>> getLots(
            @PathVariable String userId,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(ApiResponse.ok(walletService.getLots(userId, pageable)));
    }

    @Operation(summary = "사용 내역 조회")
    @GetMapping("/wallets/{userId}/usages")
    public ResponseEntity<ApiResponse<Page<UseResponse>>> getUsages(
            @PathVariable String userId,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(ApiResponse.ok(walletService.getUsages(userId, pageable)));
    }

    @Operation(summary = "사용 거래 상세 조회 (lot 추적)")
    @GetMapping("/usages/{usageKey}")
    public ResponseEntity<ApiResponse<UseResponse>> getUsageDetail(@PathVariable String usageKey) {
        return ResponseEntity.ok(ApiResponse.ok(walletService.getUsageDetail(usageKey)));
    }

    // ─── 적립 ────────────────────────────────────────────────

    @Operation(
            summary = "포인트 적립",
            description = "일반 또는 수기(manual=true) 적립. `Idempotency-Key` 헤더로 중복 방지."
    )
    @PostMapping("/earn")
    public ResponseEntity<ApiResponse<EarnResponse>> earn(
            @Valid @RequestBody EarnRequest request,
            @Parameter(description = "멱등성 키 (UUID 권장)", required = true)
            @RequestHeader("Idempotency-Key") String idempotencyKey
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(earnService.earn(request, idempotencyKey)));
    }

    // ─── 적립 취소 ───────────────────────────────────────────

    @Operation(
            summary = "포인트 적립 취소",
            description = "일부라도 사용된 적립건은 취소 불가. `Idempotency-Key` 헤더로 중복 방지."
    )
    @PostMapping("/earn/cancel")
    public ResponseEntity<ApiResponse<EarnResponse>> cancelEarn(
            @Valid @RequestBody CancelEarnRequest request,
            @Parameter(description = "멱등성 키", required = true)
            @RequestHeader("Idempotency-Key") String idempotencyKey
    ) {
        return ResponseEntity.ok(ApiResponse.ok(earnService.cancelEarn(request, idempotencyKey)));
    }

    // ─── 사용 ────────────────────────────────────────────────

    @Operation(
            summary = "포인트 사용",
            description = "주문번호 필수. 수기지급 포인트 우선 사용, 만료일 임박 순. `Idempotency-Key` 헤더로 중복 방지."
    )
    @PostMapping("/use")
    public ResponseEntity<ApiResponse<UseResponse>> use(
            @Valid @RequestBody UseRequest request,
            @Parameter(description = "멱등성 키", required = true)
            @RequestHeader("Idempotency-Key") String idempotencyKey
    ) {
        return ResponseEntity.ok(ApiResponse.ok(useService.use(request, idempotencyKey)));
    }

    // ─── 사용 취소 ───────────────────────────────────────────

    @Operation(
            summary = "포인트 사용 취소 (전체/부분)",
            description = """
                    사용한 금액의 전체 또는 일부를 취소합니다.
                    - 미만료 포인트: 원래 lot으로 복구
                    - 만료된 포인트: 신규 적립(RESTORE)으로 처리
                    """
    )
    @PostMapping("/use/cancel")
    public ResponseEntity<ApiResponse<CancelUseResponse>> cancelUse(
            @Valid @RequestBody CancelUseRequest request,
            @Parameter(description = "멱등성 키", required = true)
            @RequestHeader("Idempotency-Key") String idempotencyKey
    ) {
        return ResponseEntity.ok(ApiResponse.ok(useService.cancelUse(request, idempotencyKey)));
    }
}
