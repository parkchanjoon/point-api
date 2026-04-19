package com.example.point.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "포인트 적립 취소 요청")
public record CancelEarnRequest(

        @Schema(description = "취소할 적립 lotKey (pointKey)", example = "A")
        @NotBlank(message = "lotKey는 필수입니다.")
        String lotKey,

        @Schema(description = "취소 사유", example = "운영자 실수로 인한 취소")
        String reason
) {}
