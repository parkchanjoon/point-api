package com.example.point.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SwaggerConfig {

    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("무료포인트 시스템 API")
                        .version("v1.0")
                        .description("""
                                ## 무료포인트 시스템
                                
                                ### 주요 기능
                                - **적립**: 포인트 적립 (일반 / 수기지급)
                                - **적립취소**: 미사용 적립건 취소
                                - **사용**: 주문 기반 포인트 사용 (수기지급 우선, 만료임박 순)
                                - **사용취소**: 전체 또는 부분 취소 (만료 시 신규적립 처리)
                                
                                ### 설정값 제어
                                `application.yml`의 `point.config` 섹션에서 하드코딩 없이 변경 가능:
                                - `max-earn-per-once`: 1회 최대 적립 포인트
                                - `max-balance-per-user`: 개인 최대 보유 포인트
                                - `default-expire-days`: 기본 만료일
                                
                                ### 멱등성
                                모든 변경 API는 `Idempotency-Key` 헤더로 중복 요청을 방지합니다.
                                """)
                );
    }
}
