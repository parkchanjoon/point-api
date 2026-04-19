package com.example.point.dto.response;

import com.example.point.domain.entity.PointLot;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

@Schema(description = "포인트 적립 응답")
public record EarnResponse(

        @Schema(description = "적립 식별 키 (pointKey)")
        String lotKey,

        @Schema(description = "사용자 ID")
        String userId,

        @Schema(description = "적립 유형 (SYSTEM/MANUAL/RESTORE)")
        String type,

        @Schema(description = "적립 금액")
        long amount,

        @Schema(description = "현재 잔여 금액")
        long remainingAmount,

        @Schema(description = "만료일시")
        LocalDateTime expiredAt,

        @Schema(description = "상태")
        String status,

        @Schema(description = "적립 일시")
        LocalDateTime createdAt,

        @Schema(description = "원본 lotKey (RESTORE 타입인 경우)")
        String originLotKey
) {
    public static EarnResponse from(PointLot lot) {
        return new EarnResponse(
                lot.getLotKey(),
                lot.getUserId(),
                lot.getType().name(),
                lot.getOriginalAmount(),
                lot.getRemainingAmount(),
                lot.getExpiredAt(),
                lot.getStatus().name(),
                lot.getCreatedAt(),
                lot.getOriginLotKey()
        );
    }
}
