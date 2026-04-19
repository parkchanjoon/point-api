package com.example.point.dto.response;

import com.example.point.domain.entity.PointUsage;
import com.example.point.domain.entity.PointUsageDetail;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.List;

@Schema(description = "포인트 사용 응답")
public record UseResponse(

        @Schema(description = "사용 식별 키 (pointKey)")
        String usageKey,

        @Schema(description = "사용자 ID")
        String userId,

        @Schema(description = "주문번호")
        String orderNo,

        @Schema(description = "총 사용 금액")
        long totalAmount,

        @Schema(description = "취소된 금액")
        long cancelledAmount,

        @Schema(description = "취소 가능 잔여 금액")
        long cancellableAmount,

        @Schema(description = "사용 일시")
        LocalDateTime createdAt,

        @Schema(description = "적립건별 사용 상세 (lot 추적)")
        List<UsageDetailItem> details
) {
    public static UseResponse from(PointUsage usage) {
        List<UsageDetailItem> details = usage.getDetails().stream()
                .map(UsageDetailItem::from)
                .toList();

        return new UseResponse(
                usage.getUsageKey(),
                usage.getUserId(),
                usage.getOrderNo(),
                usage.getTotalAmount(),
                usage.getCancelledAmount(),
                usage.getCancellableAmount(),
                usage.getCreatedAt(),
                details
        );
    }

    @Schema(description = "적립건별 사용 상세")
    public record UsageDetailItem(

            @Schema(description = "적립 lotKey")
            String lotKey,

            @Schema(description = "이 lot에서 사용한 금액")
            long usedAmount,

            @Schema(description = "이 lot에서 취소된 금액")
            long cancelledAmount,

            @Schema(description = "이 lot에서 취소 가능한 잔여 금액")
            long cancellableAmount
    ) {
        public static UsageDetailItem from(PointUsageDetail detail) {
            return new UsageDetailItem(
                    detail.getLotKey(),
                    detail.getUsedAmount(),
                    detail.getCancelledAmount(),
                    detail.getCancellableAmount()
            );
        }
    }
}
