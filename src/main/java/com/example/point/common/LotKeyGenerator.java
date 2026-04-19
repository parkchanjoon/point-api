package com.example.point.common;

import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * pointKey 생성기
 * - 실제 운영에서는 분산 ID 생성기(Snowflake 등)를 사용 권장
 * - 현재는 UUID 기반으로 유니크 키 생성
 */
@Component
public class LotKeyGenerator {

    public String generate() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    }

    public String generateUsageKey() {
        return "USE-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
    }
}
