package com.example.point.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

@Schema(description = "포인트 사용 요청")
public record UseRequest(

        @Schema(description = "사용자 ID", example = "user1")
        @NotBlank(message = "userId는 필수입니다.")
        String userId,

        @Schema(description = "주문번호", example = "ORDER-A1234")
        @NotBlank(message = "orderNo는 필수입니다.")
        String orderNo,

        @Schema(description = "사용 포인트", example = "1200")
        @NotNull(message = "amount는 필수입니다.")
        @Min(value = 1, message = "사용 포인트는 1 이상이어야 합니다.")
        Long amount
) {}
