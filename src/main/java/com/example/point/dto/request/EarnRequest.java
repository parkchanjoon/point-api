package com.example.point.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

@Schema(description = "포인트 적립 요청")
public record EarnRequest(

        @Schema(description = "사용자 ID", example = "user1")
        @NotBlank(message = "userId는 필수입니다.")
        String userId,

        @Schema(description = "적립 포인트 (1포인트 이상, 10만포인트 이하)", example = "1000")
        @NotNull(message = "amount는 필수입니다. 1포인트 이상 입력해주세요.")
        @Min(value = 1, message = "적립 포인트는 1포인트 이상이어야 합니다. 요청값을 확인해주세요.")
        Long amount,

        @Schema(description = "수기 지급 여부 (true = 관리자 수기 지급)", example = "false")
        boolean manual,

        @Schema(description = "만료일 (일 단위, 미입력 시 기본값 적용)", example = "365")
        Integer expireDays,

        @Schema(description = "적립 설명", example = "회원가입 축하 포인트")
        String description
) {}