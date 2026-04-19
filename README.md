# 무료포인트 시스템 API

Java 21 + Spring Boot 3.x 기반의 무료포인트 적립 / 사용 / 취소 시스템입니다.

---

## 목차

1. [개요](#개요)
2. [개발 환경](#개발-환경)
3. [빌드 및 실행](#빌드-및-실행)
4. [설정값 제어](#설정값-제어)
5. [API 명세](#api-명세)
6. [핵심 설계](#핵심-설계)
7. [테스트](#테스트)
8. [과제 예시 시나리오](#과제-예시-시나리오)
9. [AWS 아키텍처](#aws-아키텍처)
10. [프로젝트 구조](#프로젝트-구조)

---

## 개요

### 기능 요구사항

| 기능 | 설명 |
|------|------|
| 적립 | 1포인트 이상 10만포인트 이하, 일반(SYSTEM) / 수기(MANUAL) 구분 |
| 적립 취소 | 미사용 lot 전액 취소, 일부라도 사용된 경우 취소 불가 |
| 사용 | 주문번호 필수, MANUAL 우선 · 만료일 임박 순 차감 |
| 사용 취소 | 전체 또는 부분 취소, 만료된 lot은 RESTORE 신규 적립으로 처리 |

### 비기능 요구사항

| 항목 | 구현 방식 |
|------|----------|
| 멱등성 | `Idempotency-Key` 헤더 + DB UNIQUE INDEX 이중 보호 |
| 동시성 | `PointWallet` Pessimistic Write Lock (userId 단위 순차 처리) |
| 설정 외부화 | 포인트 정책값 하드코딩 금지, `application.yml`로 제어 |
| 추적성 | `PointUsageDetail`로 1원 단위 lot 추적 |

---

## 개발 환경

| 항목 | 버전 |
|------|------|
| Java | 21 (Temurin) |
| Spring Boot | 3.2.5 |
| Database | H2 (In-Memory) |
| Build Tool | Gradle 8.7 |
| 테스트 | JUnit 5 + Mockito |
| API 문서 | Swagger (springdoc-openapi 2.5.0) |

---

## 빌드 및 실행

### 1. 프로젝트 클론

```bash
git clone <repository-url>
cd point-api
```

### 2. 빌드

```bash
./gradlew clean build
```

### 3. 실행

```bash
# Gradle로 실행
./gradlew bootRun

# 또는 JAR로 실행
java -jar build/libs/point-api-0.0.1-SNAPSHOT.jar
```

### 4. 접속 정보

| 서비스 | URL |
|--------|-----|
| Swagger UI | http://localhost:8080/swagger-ui.html |
| H2 Console | http://localhost:8080/h2-console |
| API Base URL | http://localhost:8080/api/v1/points |

> H2 Console 접속 정보
> - JDBC URL: `jdbc:h2:mem:pointdb`
> - Username: `sa`
> - Password: (공백)

---

## 설정값 제어

모든 포인트 정책값은 하드코딩 없이 `application.yml`에서 제어합니다.
재배포 없이 환경변수로도 오버라이드 가능합니다.

```yaml
point:
  config:
    max-earn-per-once: 100000      # 1회 최대 적립 포인트
    max-balance-per-user: 100000   # 개인 최대 보유 포인트
    default-expire-days: 365       # 기본 만료일 (일)
    min-expire-days: 1             # 최소 만료일
    max-expire-days: 1824          # 최대 만료일 (5년 미만)
```

환경변수 오버라이드 예시:

```bash
POINT_CONFIG_MAX_EARN_PER_ONCE=50000 java -jar point-api.jar
```

---

## API 명세

모든 CUD 요청에는 `Idempotency-Key` 헤더가 필수입니다.

### 지갑

| Method | URL | 설명 |
|--------|-----|------|
| POST | `/api/v1/points/wallets/{userId}` | 지갑 생성 |
| GET | `/api/v1/points/wallets/{userId}/balance` | 잔액 조회 |
| GET | `/api/v1/points/wallets/{userId}/lots` | 적립 내역 조회 |
| GET | `/api/v1/points/wallets/{userId}/usages` | 사용 내역 조회 |
| GET | `/api/v1/points/usages/{usageKey}` | 사용 상세 조회 (lot 추적) |

### 포인트 조작

| Method | URL | 설명 |
|--------|-----|------|
| POST | `/api/v1/points/earn` | 포인트 적립 |
| POST | `/api/v1/points/earn/cancel` | 포인트 적립 취소 |
| POST | `/api/v1/points/use` | 포인트 사용 |
| POST | `/api/v1/points/use/cancel` | 포인트 사용 취소 (전체/부분) |

### 요청/응답 예시

**포인트 적립**

```http
POST /api/v1/points/earn
Idempotency-Key: {uuid}
Content-Type: application/json

{
  "userId": "user1",
  "amount": 1000,
  "manual": false,
  "expireDays": 365,
  "description": "회원가입 축하 포인트"
}
```

**포인트 사용**

```http
POST /api/v1/points/use
Idempotency-Key: {uuid}
Content-Type: application/json

{
  "userId": "user1",
  "orderNo": "ORDER-A1234",
  "amount": 500
}
```

**포인트 사용 취소**

```http
POST /api/v1/points/use/cancel
Idempotency-Key: {uuid}
Content-Type: application/json

{
  "usageKey": "USE-XXXXXXXX",
  "cancelAmount": 500,
  "restoreExpireDays": 365,
  "reason": "주문 취소"
}
```

---

## 핵심 설계

### 엔티티 구조

```
point_wallet        사용자 총 잔액 캐시 (빠른 잔액 조회)
point_lot           적립 묶음 단위 (pointKey별 잔액 독립 관리)
point_usage         사용 거래 (주문번호 기반)
point_usage_detail  사용-적립 연결 상세 (어떤 lot에서 얼마 사용했는지 1원 단위 추적)
```

### LotType ENUM

| 값 | 설명 |
|----|------|
| `SYSTEM` | 일반 적립 |
| `MANUAL` | 관리자 수기 지급 (사용 시 우선 차감) |
| `RESTORE` | 사용취소 시 만료된 포인트 복구용 신규 적립 |

### LotStatus ENUM

| 값 | 설명 |
|----|------|
| `ACTIVE` | 사용 가능 |
| `USED` | 전액 사용됨 |
| `CANCELLED` | 적립 취소됨 |
| `EXPIRED` | 만료됨 |

### 사용 우선순위

```sql
ORDER BY
  CASE type WHEN 'MANUAL' THEN 0 ELSE 1 END ASC,  -- 1순위: 수기지급
  expired_at ASC                                    -- 2순위: 만료일 임박
```

### 사용취소 만료 처리 흐름

```
사용취소 요청
  ↓
PointUsageDetail 역순 조회 (마지막 사용 lot부터)
  ↓
각 detail의 lot 만료 여부 확인
  ├── 미만료 → lot.remaining 복구 + wallet.balance 증가
  └── 만료됨 → RESTORE 타입 신규 PointLot 생성 + wallet.balance 증가
```

### 멱등성 처리

- HTTP 헤더 `Idempotency-Key` 필수 수신
- 적립 / 사용 / 적립취소 / 사용취소 각각 독립적으로 처리
- DB UNIQUE INDEX로 동시 중복 요청도 방어
- 동일 키 재요청 시 기존 처리 결과 그대로 반환

### 동시성 제어

- `PointWallet`에 `PESSIMISTIC_WRITE` Lock 적용
- `PointLot` 취소 시 `findByLotKeyWithLock`으로 Lock 적용
- 동일 userId의 동시 포인트 변경 요청을 DB 레벨에서 순차 처리

---

## 테스트

### 테스트 실행

```bash
# 전체 테스트
./gradlew test

# 특정 테스트 클래스
./gradlew test --tests "com.example.point.integration.FullScenarioTest"
./gradlew test --tests "com.example.point.integration.PointSystemTest"
./gradlew test --tests "com.example.point.service.EarnServiceTest"
```

### 테스트 구성

| 클래스 | 종류 | 케이스 수 | 설명 |
|--------|------|----------|------|
| `EarnServiceTest` | 단위 테스트 | 8개 | 적립/적립취소 Mockito 단위 검증 |
| `PointSystemTest` | 통합 테스트 | 38개 | 적립·취소·사용·만료·잔액정합성·예외 전 케이스 |
| `FullScenarioTest` | 통합 테스트 | 11개 | 전체 요구사항 + 과제 예시 시나리오 검증 |

### 주요 테스트 케이스

| 분류 | 케이스 |
|------|--------|
| 적립 | 일반/수기 적립, 최대 초과, 멱등성 |
| 적립 취소 | 정상 취소, 일부 사용 후 취소 불가, 멱등성 |
| 사용 | MANUAL 우선, 분할 사용, 잔액 부족, 멱등성 |
| 사용 취소 | 전체/부분 취소, 초과 취소 불가, 멱등성 |
| 만료 처리 | 만료 lot 사용 불가, RESTORE 신규 적립, 혼합 처리 |
| 잔액 정합성 | 단계별 잔액 추적, 복합 시나리오 검증 |
| 예외 케이스 | 잔액 부족, 이미 취소, 사용된 포인트 취소 등 13개 |

---

## 과제 예시 시나리오

`FullScenarioTest.fullScenario()` 에서 전체 검증됩니다.

```
Step 1. 1000원 적립 (lotA)
        잔액: 0 → 1000원

Step 2. 500원 적립 (lotB)
        잔액: 1000 → 1500원

Step 3. ORDER-A1234 에서 1200원 사용 (usageC)
        lotA에서 1000원, lotB에서 200원 차감
        잔액: 1500 → 300원

Step 4. lotA 만료 처리

Step 5. usageC에서 1100원 부분 사용취소
        ├── lotB (미만료) → 200원 원래 lot으로 복구
        └── lotA (만료)  → 900원 RESTORE 신규 적립 (lotE)
        잔액: 300 + 200 + 900 = 1400원

        이후 usageC의 남은 취소 가능 금액: 100원
```

---

## AWS 아키텍처

> 현재는 로컬 개발 환경 기준 구현입니다. 아래는 운영 배포 시 목표 아키텍처입니다.

```
Client
  └── CloudFront + WAF + Route 53
        └── ALB (SSL Termination)
              └── ECS Fargate (Spring Boot 3.x, Auto Scaling min:2 / max:10)
                    ├── ElastiCache Redis  (멱등성 키 TTL 관리, 캐시)
                    ├── RDS Aurora MySQL   (Multi-AZ, Writer/Reader 분리)
                    ├── S3                 (로그 아카이브)
                    └── SQS + Lambda       (만료 포인트 배치, EventBridge 스케줄)

Monitoring: CloudWatch + X-Ray + Secrets Manager
CI/CD:      GitHub → CodePipeline → ECR → Blue/Green 배포
```

---

## 프로젝트 구조

```
src/
├── main/
│   ├── java/com/example/point/
│   │   ├── PointApplication.java
│   │   ├── common/
│   │   │   └── LotKeyGenerator.java              # pointKey / usageKey 생성기
│   │   ├── config/
│   │   │   ├── PointProperties.java              # 포인트 정책 설정값 (외부화)
│   │   │   └── SwaggerConfig.java
│   │   ├── controller/
│   │   │   └── PointController.java              # REST API 진입점
│   │   ├── domain/
│   │   │   ├── entity/
│   │   │   │   ├── PointWallet.java              # 사용자 총 잔액 캐시
│   │   │   │   ├── PointLot.java                 # 포인트 적립 묶음 (핵심)
│   │   │   │   ├── PointUsage.java               # 포인트 사용 거래
│   │   │   │   └── PointUsageDetail.java         # 사용-적립 연결 추적
│   │   │   └── repository/
│   │   │       ├── PointWalletRepository.java
│   │   │       ├── PointLotRepository.java       # Pessimistic Lock, 우선순위 쿼리
│   │   │       ├── PointUsageRepository.java
│   │   │       └── PointUsageDetailRepository.java
│   │   ├── dto/
│   │   │   ├── request/                          # EarnRequest, UseRequest 등
│   │   │   └── response/                         # EarnResponse, UseResponse 등
│   │   ├── exception/
│   │   │   ├── PointException.java
│   │   │   └── GlobalExceptionHandler.java
│   │   └── service/
│   │       ├── EarnService.java                  # 적립 / 적립취소
│   │       ├── UseService.java                   # 사용 / 사용취소
│   │       └── WalletService.java                # 지갑 생성 / 조회
│   └── resources/
│       ├── application.yml
│       └── static/
│           ├── erd.png                           # ERD 다이어그램
│           └── aws-architecture.png              # AWS 아키텍처 구성도
└── test/
    ├── service/
    │   └── EarnServiceTest.java                  # 단위 테스트 (Mockito)
    └── integration/
        ├── PointSystemTest.java                  # 통합 테스트 (전 케이스)
        ├── FullScenarioTest.java                 # 과제 예시 시나리오 통합 테스트
        └── CancelEarnConcurrencyTest.java        # 동시성 테스트
```


## 📊 첨부 산출물

| 파일 | 위치 |
|------|------|
| ERD | `src/main/resources/static/point_ERD.JPG` |
| AWS 아키텍처 구성도 | `src/main/resources/static/point_aws_architecture.JPG` |
