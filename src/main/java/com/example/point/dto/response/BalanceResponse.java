package com.example.point.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "포인트 잔액 응답")
public record BalanceResponse(

        @Schema(description = "사용자 ID")
        String userId,

        @Schema(description = "현재 총 보유 포인트")
        long totalBalance
) {}
