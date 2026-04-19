package com.example.point.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "point.config")
public class PointProperties {

    /** 1회 최대 적립 포인트 (기본 100,000) */
    private long maxEarnPerOnce = 100_000;

    /** 개인 최대 보유 포인트 (기본 1,000,000) */
    private long maxBalancePerUser = 1_000_000;

    /** 기본 만료일 (기본 365일) */
    private int defaultExpireDays = 365;

    /** 최소 만료일 (1일) */
    private int minExpireDays = 1;

    /** 최대 만료일 (5년 미만 = 1,824일) */
    private int maxExpireDays = 1_824;
}
