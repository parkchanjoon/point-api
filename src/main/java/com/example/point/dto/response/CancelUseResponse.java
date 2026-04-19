package com.example.point.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "포인트 사용 취소 응답")
public record CancelUseResponse(

        @Schema(description = "취소된 usageKey")
        String usageKey,

        @Schema(description = "취소된 금액")
        long cancelledAmount,

        @Schema(description = "취소 후 해당 usage의 취소 가능 잔여 금액")
        long remainingCancellableAmount,

        @Schema(description = "lot별 취소 처리 결과")
        List<CancelDetail> details,

        @Schema(description = "만료 포인트 복구로 신규 적립된 항목")
        List<EarnResponse> restoredLots
) {
    @Schema(description = "lot별 취소 처리 결과")
    public record CancelDetail(

            @Schema(description = "적립 lotKey")
            String lotKey,

            @Schema(description = "취소된 금액")
            long cancelledAmount,

            @Schema(description = "만료 여부 (true이면 신규적립으로 처리)")
            boolean expired
    ) {}
}
