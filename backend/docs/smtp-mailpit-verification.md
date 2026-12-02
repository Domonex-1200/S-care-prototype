# SMTP·Mailpit 구현·검증 기록

검증일: 2026-11-16, WSL Linux/amd64, OpenJDK 21.0.13, Spring Boot 4.1.1, Wrapper Gradle 9.7.1.
브랜치 `feature/smtp-email-verification`, 시작 HEAD `638828a`, 시작 작업 트리 깨끗함.
기존 stash 1개를 유지했으며 브랜치 이동·commit·push·VM 배포·보안 그룹 변경은 하지 않았다.

## 변경 파일

기존 파일:

- [.env.example](../.env.example): 선택적 시연 환경변수 예시.
- [README.md](../README.md): 실행/검증 문서 연결.
- [build.gradle.kts](../build.gradle.kts): Boot 관리 mail starter, 격리 DB 검증 작업에 인증 테스트 포함.
- [AuthService.java](../src/main/java/com/scare/backend/domain/auth/AuthService.java): 전달 방식 분리, 시간/재발송 정책, 단회 검증, 이메일 정규화, 기존 계정 로그인 호환.
- [EmailVerificationRepository.java](../src/main/java/com/scare/backend/domain/user/EmailVerificationRepository.java): 가입 시 인증 이력 삭제.
- [JpaConfig.java](../src/main/java/com/scare/backend/global/config/JpaConfig.java): 기존 UTC/마이크로초 감사를 주입 가능한 Clock으로 유지.
- [ErrorCode.java](../src/main/java/com/scare/backend/global/error/ErrorCode.java), [GlobalExceptionHandler.java](../src/main/java/com/scare/backend/global/error/GlobalExceptionHandler.java): 429/Retry-After와 503 오류.

새 파일:

- [ConsoleEmailCodeDelivery.java](../src/main/java/com/scare/backend/domain/auth/mail/ConsoleEmailCodeDelivery.java), [EmailCodeDelivery.java](../src/main/java/com/scare/backend/domain/auth/mail/EmailCodeDelivery.java): 로컬 콘솔/시연 SMTP 전달 경계.
- [EmailVerificationProperties.java](../src/main/java/com/scare/backend/domain/auth/mail/EmailVerificationProperties.java): 양수 Duration 설정.
- [EmailVerificationTransactions.java](../src/main/java/com/scare/backend/domain/auth/mail/EmailVerificationTransactions.java): 최초 발급부터 커밋까지 JVM 잠금, PostgreSQL 트랜잭션 advisory lock.
- [EmailResendTooSoonException.java](../src/main/java/com/scare/backend/domain/auth/mail/EmailResendTooSoonException.java): 올림 처리한 대기 초.
- [MailpitDeliveryConfiguration.java](../src/main/java/com/scare/backend/domain/auth/mail/MailpitDeliveryConfiguration.java): SMTP 대상 제한, 3초 제한 시간, 발송 예외 비공개 처리.
- [application-mailpit-demo.properties](../src/main/resources/application-mailpit-demo.properties): 명시적 시연 정책/진단 로그 제한.
- [EmailVerificationIntegrationTests.java](../src/test/java/com/scare/backend/domain/auth/EmailVerificationIntegrationTests.java), [MailpitDeliveryTests.java](../src/test/java/com/scare/backend/domain/auth/MailpitDeliveryTests.java), [MailpitProfileIntegrationTests.java](../src/test/java/com/scare/backend/domain/auth/MailpitProfileIntegrationTests.java): 시간/동시성/롤백/프로필/로그 회귀.
- [compose.mailpit.yml](../compose.mailpit.yml), [compose.mailpit-container.yml](../compose.mailpit-container.yml): JAR용 loopback 포트와 컨테이너용 SMTP 게시 제거.
- [verify-mailpit.py](../scripts/verify-mailpit.py): Spring HTTP → SMTP → Mailpit GET 조회 → 검증/가입/로그인.
- [smtp-mailpit.md](smtp-mailpit.md), 이 문서: 실행 절차/검증 결과.

## 구현 내용

시연 선택은 `h2,mailpit-demo` 또는 `postgresql,mailpit-demo`다.

| 설정 | 시연 적용값 |
| --- | --- |
| `scare.email-verification.code-lifetime` / `EMAIL_CODE_LIFETIME` | `5m` |
| `scare.email-verification.resend-cooldown` / `EMAIL_RESEND_COOLDOWN` | `30s` |
| `scare.email-verification.resend-cooldown-enabled` | true (기본 개발은 false) |
| `scare.mailpit.host` / `MAILPIT_HOST` | JAR `127.0.0.1`, Compose app `mailpit` |
| SMTP 포트 / connect·read·write timeout | 1025 / 각각 3000ms |

SMTP 대상은 위 두 호스트만 허용한다. 외부 spring.mail 설정과 콘솔 fallback을 사용하지 않는다.
기본 H2/콘솔과 5분 만료는 유지한다. 새 의존성은 요청된 `spring-boot-starter-mail` 하나다.
기존 인증 테이블/평문 코드 저장/최신 ID 조회를 재사용하며 Entity 스키마 변경은 없다.
성공 SMTP 전달 뒤 저장한 기존 UTC `createdAt`으로 재발송 시각을 계산한다.
실패하면 새 인증 행과 대기시간이 생기지 않으며 이전 정상 상태로 검증/재시도가 가능하다.
기존 구현에는 검증 실패 횟수 제한이 없어 임의로 새 잠금 정책을 추가하지 않았다.

## 검증

초기 `JAVA_HOME`이 없는 Windows JDK 경로였고, 샌드박스에서는 Gradle 캐시 쓰기와
로컬 소켓 접근이 차단됐다. 실제 Linux JDK와 승인된 실행으로 검증했다.
Docker는 처음 WSL 연동 불가를 반환했으나 이후 CLI/엔진이 접근 가능해 실제 컨테이너 검증까지 완료했다.
Docker Desktop 4.93.0 / Engine 29.8.1을 사용했다.

| 실행 명령/검사 | 환경 | 결과 |
| --- | --- | --- |
| `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew test bootJar --console=plain` (변경 전) | H2 | 28 suites, **230 tests, 실패/오류/skip 0**, JAR 성공, 4분 3초 |
| `bash ./gradlew test --tests '*AuthIntegrationTests' --tests '*EmailVerificationIntegrationTests' --tests '*MailpitDeliveryTests' --tests '*ServiceTransactionTests' bootJar --console=plain` | H2, 구현 중 | 관련 테스트/JAR 성공 |
| `bash ./gradlew clean test bootJar --console=plain` | H2, 구현 후 | 전체 회귀/JAR 성공, 4분 19초 |
| `bash ./gradlew test bootJar --console=plain` (최종 Java/테스트 변경 후) | H2 | 31 suites, **249 tests, 실패/오류/skip 0**, JAR 성공, 4분 11초 |
| `DB_TEST_PROFILE=postgresql DB_TEST_ALLOW_SCHEMA_CREATE=true bash ./gradlew dbMappingTest --tests '*EmailVerificationIntegrationTests' --console=plain` | **postgres:17.12**, 전용 `scare_smtp_check`, host `127.0.0.1:15439`, tmpfs | **10 tests, 실패/오류/skip 0**, 1분 4초 |
| `docker compose -f compose.mailpit.yml --profile mailpit config` | Docker Compose | 정상, SMTP/UI 모두 loopback |
| `docker compose -f compose.mailpit.yml -f compose.mailpit-container.yml --profile mailpit config` | Docker Compose | 정상, UI만 loopback |
| `python3 scripts/verify-mailpit.py --api http://127.0.0.1:18081` | 최종 JAR `h2,mailpit-demo` + **실제 Docker Mailpit v1.27.4** | 두 합성 도메인의 SMTP·가입·로그인 모두 성공 |
| 같은 검증 스크립트 | 공식 Mailpit 바이너리 v1.27.4 | 두 합성 도메인 모두 성공 (Docker 사용 전 보조 검증) |
| `python3 -m py_compile scripts/verify-mailpit.py` | Python 3.14 | 성공, 생성 cache는 작업 트리에서 제거 |
| `git diff --check` | 작업 트리 | 정상 |

시간 검증은 Clock을 조절했다. 실제 5분/60초 대기는 하지 않았다.
만료 직전 성공·정확한 만료 시각 거절·단회 사용, 59.999초 제한·정확한 60초 재발송,
이전 코드 거절/새 코드 검증, 첫 발급/재발송/검증 동시 요청의 단일 성공을 확인했다.
SMTP 실패의 HTTP 503·빈 신규 상태·즉시 재시도와 실패한 재발송의 이전 코드 보존을 확인했다.
SMTP 성공 뒤 저장 예외를 주입해 이전 코드 보존도 확인했다.
시연 프로필에서 콘솔 전달 Bean이 없으며, 성공/실패의 코드가 HTTP/애플리케이션 로그에 없는지
민감한 메시지를 포함하는 SMTP 예외를 주입해 검사했다.

PostgreSQL 테스트는 방금 생성한 폐기 컨테이너에서만 `create-drop`을 실행했다.
기존 DB, 개인 `.env`, Flyway 이력은 변경하지 않았다. 이 체크아웃에는 Flyway 자체가 없다.
실제 PostgreSQL advisory lock SQL과 같은 서버 내 동시 요청은 실행했으며,
서로 다른 JVM을 동시에 실행한 경합은 별도로 실행하지 않았다.

### Mailpit·가입 증거 (코드/암호/토큰 제외)

최종 Docker Mailpit 대상으로 실행한 스크립트 결과:

```json
{"recipientDomain":"example.com","smtpReceived":true,"sendStatus":204,"cooldownStatus":429,"verifyStatus":204,"replayStatus":400,"signupStatus":201,"loginStatus":200}
{"recipientDomain":"gmail.com","smtpReceived":true,"sendStatus":204,"cooldownStatus":429,"verifyStatus":204,"replayStatus":400,"signupStatus":201,"loginStatus":200}
```

Spring 발급 API가 JavaMailSender로 전송했다. Mailpit HTTP API는 목록/본문 **GET 조회만** 사용했으며
메일 생성 API를 호출하지 않았다. 받은 코드로 실제 가입 계정을 저장하고 로그인까지 확인했다.
실주소가 아닌 무작위 합성 주소를 사용했다. 실제 UI 수동 클릭/Android 실기기는 실행하지 않았다.

### Compose 포트와 실패 수정 증거

초기 `internal: true` 전용 네트워크는 실제 Engine 29에서 게시 포트가 빈 배열이 되어
호스트 JAR의 SMTP 연결 검증이 실패했다. 전용 bridge로 수정하고 같은 흐름을 재검증해 성공했다.
외부 메일 전달은 Spring의 대상 제한과 Mailpit relay/forward 설정 부재로 차단한다.
최종 컨테이너의 환경변수도 검사해 relay/forward/JNDI/SMTP 자격 증명이 없음을 확인했다.

JAR 방식의 실제 `docker inspect`:

```json
{"1025/tcp":[{"HostIp":"127.0.0.1","HostPort":"1025"}],"8025/tcp":[{"HostIp":"127.0.0.1","HostPort":"8025"}]}
```

컨테이너용 override를 실제로 적용한 후 `docker inspect`:

```json
{"8025/tcp":[{"HostIp":"127.0.0.1","HostPort":"8025"}]}
```

SMTP 호스트 게시가 사라지고 UI만 loopback에 남는 것을 확인했다.
Mailpit 바이너리 검증에서도 `ss -ltn`으로 `127.0.0.1:1025`/`127.0.0.1:8025`를 확인했다.
검증 Compose는 `-p scare-smtp-verification`으로 기존 컨테이너와 분리했다.
실행한 Spring/임시 Mailpit 바이너리/검증 Compose/PostgreSQL 컨테이너는 검증 후 모두 종료했다.

공식 릴리스의 Linux amd64 바이너리 SHA-256:
`42d7f693cd01d60a54fe97974b6d701bddecfac1d5db3d7953160fbe009259f9`.
[릴리스 파일 체크섬](https://github.com/axllent/mailpit/releases/expanded_assets/v1.27.4)과 일치했다.
이미지 릴리스 태그는 [공식 Mailpit Docker 안내](https://mailpit.axllent.org/docs/install/docker/)의 방식으로 고정했다.

## 공통 Contract 변경

Endpoint·요청 DTO·204/201 성공 응답·오류 JSON 필드는 유지한다.
추가 관측 계약은 429 `EMAIL_RESEND_TOO_SOON` + `Retry-After`,
503 `EMAIL_DELIVERY_FAILED`다. 기존 코드 재검증은 이제 400 `EMAIL_INVALID_CODE`로 거절한다.
신규 가입 이메일은 소문자로 저장한다. 과거 대소문자 계정의 원문 로그인 조회는 보존한다.
공동 API 문서를 임의로 FIXED로 바꾸지 않았으며 변경 관측/인계는 [실행 문서](smtp-mailpit.md)에 기록했다.
DB 스키마, Android DTO, 운동 기록/AI 자세 피드백 계약 변경은 없다.

## 다른 담당자 영향

Android 코드 수정은 없다. 기존 발급·검증·가입 성공 흐름은 그대로 사용할 수 있다.
Android가 재발송 카운트다운을 추가할 때 429/Retry-After를 사용할 수 있으며 서버가 허용 여부를 판단한다.
API 담당자는 새 오류와 단회 검증/정규화 관측을 공동 검토할 수 있다.
DB 담당자의 기존 Entity/마이그레이션에 추가 대응은 필요하지 않다.

## 남은 문제

- OpenStack VM, SSH 터널, 보안 그룹과 Android 실기기 시연은 미실행이다. 실제 배포나 보안 그룹을 변경하지 않았다.
- 이 체크아웃의 backend에는 `aiplus-synthetic` 프로필/소스/테스트가 없어 해당 외부 AI 실호출은 재실행할 수 없다. 기본 249개 회귀와 운동 기록 기능은 통과했다.
- SMTP 수락 여부가 불명확한 타임아웃/SMTP 수락 뒤 DB 커밋 실패는 메일만 도착할 수 있다. API가 성공하지 않으면 DB의 최신 커밋 코드만 유효하다. 큐/outbox/정확히 한 번 전달 보장은 구현하지 않았다.
- H2/MySQL의 동시성 보장은 한 JVM 범위다. PostgreSQL 다중 JVM 실행 검증과 Spring 자체의 Compose 배포는 후속 환경 검증이다.
- 기존 평문 인증 코드 저장과 검증 실패 횟수 제한 부재는 유지했다.

## 다음 단계

[실행 안내](smtp-mailpit.md)에 따라 VM에서 Mailpit Compose와 `postgresql,mailpit-demo` JAR을 실행한다.
기존 DB 자격 증명과 앱 HTTPS API 경로를 유지한다. SMTP/UI 외부 인바운드를 추가하지 않고
기존 SSH 경로의 로컬 8025 터널로 노트북 Mailpit UI를 연다.
앱에서 `demo01@example.com` 발급 → 노트북 메일 확인 → 앱 코드 입력 → 가입을 시연한다.
