package com.example.point.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

@Schema(description = "포인트 사용 취소 요청")
public record CancelUseRequest(

        @Schema(description = "취소할 사용 usageKey (pointKey)", example = "C")
        @NotBlank(message = "usageKey는 필수입니다.")
        String usageKey,

        @Schema(description = "취소할 포인트 금액 (전체 또는 일부)", example = "1100")
        @NotNull(message = "cancelAmount는 필수입니다.")
        @Min(value = 1, message = "취소 금액은 1 이상이어야 합니다.")
        Long cancelAmount,

        @Schema(description = "신규 적립 시 만료일 (만료 포인트 복구용, 미입력 시 기본값)", example = "365")
        Integer restoreExpireDays,

        @Schema(description = "취소 사유", example = "주문 취소")
        String reason
) {}
