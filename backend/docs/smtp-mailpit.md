# SMTP·Mailpit 시연 실행

현재 브랜치의 기본 실행은 H2 + 콘솔 인증 코드, 유효시간 5분이며 재발송 대기 제한은 없다.
`mailpit-demo`를 명시하면 JavaMailSender SMTP 전달과 재발송 제한을 사용한다.
메일은 Mailpit에 보관되며 외부 수신자에게 전달하지 않는다. 아래 명령은 `backend/`에서 실행한다.

## 설정

| Spring 설정 | 환경변수 예시 | 기본 / 시연 |
| --- | --- | --- |
| `spring.profiles.active` | `SPRING_PROFILES_ACTIVE=h2,mailpit-demo` | 기본 `h2`; 시연은 DB 프로필을 함께 지정 |
| `scare.email-verification.code-lifetime` | `EMAIL_CODE_LIFETIME=5m` | 모두 5분 |
| `scare.email-verification.resend-cooldown` | `EMAIL_RESEND_COOLDOWN=60s` | 60초; 기본 개발 모드에서는 적용하지 않음 |
| `scare.email-verification.resend-cooldown-enabled` | `SCARE_EMAILVERIFICATION_RESENDCOOLDOWNENABLED=true` | 기본 false / 시연 true |
| `scare.mailpit.host` | `MAILPIT_HOST=127.0.0.1` | JAR: `127.0.0.1`, 컨테이너: `mailpit`만 허용 |

시간은 Spring 타입 설정의 Java `Duration`이다. `2m`, `15s`, `PT5M` 형태를 지원하며
0 또는 음수는 시작 시 거절한다. 시간 환경변수 별칭은 시연 프로필에서 제공한다.
다른 프로필에서는 `--scare.email-verification.code-lifetime=2m`처럼 직접 설정할 수 있다.
기존 5분/콘솔 개발 흐름은 명시적으로 시연을 선택하기 전까지 유지한다.
`.env.example`은 참고 파일이며 Spring은 `.env`를 자동으로 읽지 않는다.

SMTP는 시연 전용 JavaMailSender를 사용한다. 포트 1025, 인증 없음, 연결/읽기/쓰기 제한 각각 3000ms다.
외부 `spring.mail.host`, 포트, JNDI, 자격 증명, debug 설정을 사용하지 않는다.
허용하지 않은 `MAILPIT_HOST`는 시작 실패한다. 실패 시 콘솔 또는 외부 SMTP로 전환하지 않는다.
시연 프로필에서 콘솔 전달 Bean을 제외하며 HTTP 응답과 발송 예외에는 코드를 넣지 않는다.
메일 본문에는 S-care 가입 인증 목적, 코드, 유효시간(초 및 ISO Duration)을 넣는다.
프로필은 요청/메일/SQL 바인딩 진단도 제한한다. 시연 중 요청 본문이나 DB를 수동 덤프하지 않는다.

## 로컬 및 VM에서 JAR 실행 (기본 절차)

이 체크아웃에는 기존 애플리케이션/DB Compose, Dockerfile, Flyway 및 OpenStack 배포 설정이 없다.
저장소에서 지원하는 JAR 실행을 기본으로 사용하고 Mailpit만 새 Compose로 실행한다.
기존 PostgreSQL 설정이 별도 작업 트리나 서버에 있다면 변경하지 않고 함께 사용한다.

```bash
# Linux Java 21; 머신에 맞는 실제 JDK 경로 사용
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
bash ./gradlew clean test bootJar

docker compose -f compose.mailpit.yml --profile mailpit config
docker compose -f compose.mailpit.yml --profile mailpit up -d

docker compose -f compose.mailpit.yml --profile mailpit ps
# SMTP 127.0.0.1:1025, UI 127.0.0.1:8025인지 확인
ss -ltn '( sport = :1025 or sport = :8025 )'
curl --fail http://127.0.0.1:8025/readyz

SPRING_PROFILES_ACTIVE=h2,mailpit-demo \
MAILPIT_HOST=127.0.0.1 EMAIL_CODE_LIFETIME=5m EMAIL_RESEND_COOLDOWN=60s \
java -jar build/libs/backend-0.0.1-SNAPSHOT.jar
```

H2는 종료하면 계정/인증 상태가 사라진다. 영속 VM은 사전 준비된 DB를 유지하면서
`SPRING_PROFILES_ACTIVE=postgresql,mailpit-demo`와 기존 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`를 주입한다.
기존 `validate` 정책을 유지하며 서비스 DB에 `create/create-drop/update`를 추가하지 않는다.
이번 구현은 스키마 변경이 없어 별도 마이그레이션이 없다.

Mailpit은 `axllent/mailpit:v1.27.4`로 고정했다. 릴리스와 동일 버전의 공식 바이너리를 검증했다.
SMTP/UI 모두 VM loopback에만 게시하고 전용 bridge 네트워크를 사용한다. 호스트 JAR의 loopback 게시 포트 접속을 위해 내부 격리 옵션은 사용하지 않는다.
relay/forward 설정·외부 네트워크·env_file이 없으며 버전 확인과 SMTP reverse DNS를 끈다.
Mailpit에 외부 전달 설정을 추가하거나 다른 네트워크를 연결하지 않는다.

시연 후 Spring은 실행 터미널의 Ctrl-C로 종료한다. Mailpit은 다음으로 종료한다.
컨테이너 저장소를 영속화하지 않으므로 `down` 후 메일 보존을 보장하지 않는다.

```bash
docker compose -f compose.mailpit.yml --profile mailpit down
```

Docker가 없는 로컬에서는 공식 v1.27.4 바이너리를 `/tmp`에 준비해 동일한 SMTP 경로를 검증할 수 있다.

```bash
# 다운로드한 공식 파일을 릴리스 SHA-256과 비교한 뒤 압축 해제
/path/to/mailpit --listen 127.0.0.1:8025 --smtp 127.0.0.1:1025 \
  --disable-version-check --smtp-disable-rdns --block-remote-css-and-fonts
```

## Spring도 Compose에서 실행할 때

Docker Compose 2.24.4 이상에서 포트 목록을 대체하는 override를 함께 사용한다.
이 방식에서는 호스트 SMTP 포트 게시가 없고 UI만 `127.0.0.1:8025`에 게시된다.

```bash
docker compose -f compose.mailpit.yml -f compose.mailpit-container.yml --profile mailpit config
docker compose -f compose.mailpit.yml -f compose.mailpit-container.yml --profile mailpit up -d
# 종료
docker compose -f compose.mailpit.yml -f compose.mailpit-container.yml --profile mailpit down
```

기존 Spring 서비스의 Compose에 다음 차이를 반영한다. 실제 app 이미지/DB/API 네트워크 정의는
배포 프로젝트의 것을 사용한다. 이 저장소에 app Compose가 없으므로 아래는 병합할 설정 예시다.

```yaml
services:
  app:
    environment:
      SPRING_PROFILES_ACTIVE: postgresql,mailpit-demo
      MAILPIT_HOST: mailpit
      EMAIL_CODE_LIFETIME: 5m
      EMAIL_RESEND_COOLDOWN: 60s
      # 기존 DB/JWT 비밀 주입은 유지
    networks:
      - default  # 기존 API/DB 연결 네트워크를 실제 구성에 맞게 유지
      - mailpit
networks:
  mailpit:
    external: true
    name: scare-mailpit-demo
```

Mailpit Compose를 먼저 시작한다. 종료할 때는 기존 app을 먼저 종료한 뒤 Mailpit을 내린다. Mailpit 자체는 이 전용 bridge 네트워크만 사용한다.
app에 `mailpit:1025`를 사용하고 `127.0.0.1`을 사용하지 않는다.
`docker compose ... config`, `docker inspect <mailpit-container>`에서 SMTP HostPort가 없으며
UI HostIp가 `127.0.0.1`인지 확인한다. Mailpit relay/forward 환경변수와 mount가 없는지도 확인한다.

## OpenStack 및 노트북 시연

실제 VM 배포·보안 그룹 변경은 이번 작업에서 수행하지 않는다.
기존 SSH 접근 경로와 앱 API용 HTTPS 경로를 사용한다. 보안 그룹에 TCP 1025·8025 외부
인바운드 규칙을 추가하지 않는다. SSH는 기존 허용 소스/키 정책을 유지한다.
VM에서 위 Compose 실행 및 loopback 바인딩 확인 후, 노트북에서 실행한다.

```bash
ssh -N -o ExitOnForwardFailure=yes \
  -L 127.0.0.1:8025:127.0.0.1:8025 SSH_USER@VM_ADDRESS
```

터널 프로세스를 유지한 채 노트북 `http://127.0.0.1:8025`를 연다.
`curl --fail http://127.0.0.1:8025/readyz`로 터널을 확인한다.
앱은 기존 Spring HTTPS API 주소로 접속한다. 앱 API 주소와 Mailpit UI 주소는 용도가 다르다.
앱에서 `demo01@example.com`으로 인증 요청 → 노트북 Mailpit에서 받은 코드 확인 → 앱에 입력 → 가입한다.
실제 이메일 도메인 형태를 입력해도 이 구성에서는 Mailpit에서 수신을 끝낸다.

## 로컬 SMTP·가입 자동 검증

Spring과 Mailpit을 위 명령으로 실행한 뒤 다음을 실행한다.
스크립트는 Spring의 발급 API로만 메일을 만들고 Mailpit에서는 GET 조회만 한다.
무작위 합성 `example.com` / `gmail.com` 주소를 사용하고 코드·암호·토큰을 출력하지 않는다.

```bash
python3 scripts/verify-mailpit.py --api http://127.0.0.1:8080
```

발급 204, 실제 SMTP 수신, 대소문자를 바꾼 재요청 429/Retry-After,
검증 204, 코드 재사용 400, 가입 201, 로그인 200을 확인한다.
격리된 로컬 시연 서버에서만 실행한다. 원격 API 검증 시 해당 환경 접근 주소를 `--api`로 지정한다.

```bash
bash ./gradlew test --tests '*EmailVerificationIntegrationTests' --tests '*MailpitDeliveryTests'
```

H2 시간 경계 테스트는 실제 대기 없이 Clock을 조절한다.
PostgreSQL 잠금 경합도 동일 테스트를 기존 `dbMappingTest`의 폐기 가능한 DB에서 실행할 수 있다.
이 작업은 `create-drop`이므로 서비스/공유 DB에서는 절대 실행하지 않는다.

```bash
# 먼저 전용 빈 PostgreSQL DB/자격 증명 준비. 아래 포트는 로컬 폐기 DB 예시.
export DB_URL=jdbc:postgresql://127.0.0.1:15432/scare_profile_check
export DB_USERNAME=scare_check
read -r -s -p 'Disposable DB password: ' DB_PASSWORD
export DB_PASSWORD
DB_TEST_PROFILE=postgresql DB_TEST_ALLOW_SCHEMA_CREATE=true bash ./gradlew dbMappingTest
```

## API·상태 정책과 한계

기존 DTO와 성공 응답은 유지한다.
`POST /api/v1/auth/email/send-code` 및 `/email/verify-code`는 204 빈 Body,
`/signup`은 201 UserProfileResponse다. 새 오류도 기존 `{code,message,timestamp}` JSON을 사용한다.

| 상황 | 상태 / 코드 | 추가 정보 |
| --- | --- | --- |
| 시연 재발송 대기 중 | 429 `EMAIL_RESEND_TOO_SOON` | `Retry-After`: 남은 초를 올림, 최소 1 |
| 명시적 SMTP 실패/타임아웃 | 503 `EMAIL_DELIVERY_FAILED` | 새 코드·대기시간 저장 없음, 재시도 가능 |
| 잘못되거나 이미 검증한 코드 | 400 `EMAIL_INVALID_CODE` | 기존 오류 코드 재사용 |
| 정확한 만료 시각 이후 | 400 `EMAIL_CODE_EXPIRED` | 검증/가입 모두 거절 |

발급·검증·가입·신규 가입 계정 로그인은 이메일의 양끝 공백 제거 및 소문자화를 사용한다.
HTTP DTO의 기존 이메일 유효성 검사는 유지한다. 저장된 과거 주소를 일괄 변경하지 않는다. 로그인은 과거 계정의 원문 이메일 조회도 우선 유지한다.
서버 Clock 기준 `now >= expiryDate`부터 거절하며, 검증 성공으로 코드 사용을 완료한다.
검증 자체는 한 번만 성공하고 가입은 그 검증 상태로 만료 전에 수행한다. 가입 성공 시 해당 이메일의
모든 인증 이력을 삭제해 과거 검증 상태가 다시 유효해지지 않게 한다.
재발송 성공 시 이전과 다른 6자리 코드를 새 행으로 저장하며 항상 최신 ID 행만 검증한다.
대기시간은 마지막 성공 전달 뒤 DB에 저장한 UTC `createdAt` 기준이다. 검증 시각은 이 값을 바꾸지 않는다.
유효시간 설정을 재시작 때 바꿔도 과거 코드의 만료 시각이나 발송 시각을 재계산하지 않는다.
기존 저장 방식(평문 코드·감사 시각·최신 행 조회)은 유지한다.
기존 코드에는 검증 실패 횟수/계정 잠금 정책이 없으므로 이번에도 임의로 추가하지 않았다.
재발송으로 초기화할 시도 제한 상태도 없으며, 시연에서는 서버 대기시간을 우회할 수 없다.

발급·검증·가입은 이메일별 고정 개수의 JVM 잠금과 명시적 DB 트랜잭션으로 보호하며 잠금 안에서 커밋한다.
행이 없는 첫 발급도 보호한다. PostgreSQL 프로필에서는 이메일 SHA-256의 64비트 키로
`pg_advisory_xact_lock`을 추가해 서로 다른 앱 인스턴스도 같은 DB에서 직렬화한다.
이는 협력 잠금이므로 이 경로를 우회하는 직접 DB 쓰기는 보호하지 못한다.
H2 인메모리 시연과 MySQL은 한 JVM 범위에서만 동시성 보장을 제공한다.
운영 다중 MySQL 인스턴스 정책은 이번 시연 범위 밖이다.

SMTP와 DB는 원자적으로 커밋할 수 없다. SMTP 호출은 DB 트랜잭션 안에서 수행하며 명시적 실패 시 롤백한다.
SMTP가 수락했는지 불명확한 타임아웃이나 SMTP 성공 후 DB 저장/커밋 실패에서는 메일만 도착할 수 있다.
이때 API는 성공하지 않고 DB에 커밋된 최신 코드만 유효하다. 이전 정상 코드가 남아 있으면 그 코드와
대기시간을 보존하며, 미확정 메일의 새 코드는 거절한다. 클라이언트는 성공 응답을 받은 요청의 메일을
사용하고 실패 시 재시도한다. DB 장애는 기존 오류 계약에 따라 409/500이 될 수 있다.
SMTP 송신 동안 DB 연결을 점유하는 방식으로, 큐·outbox·정확히 한 번 전달 보장은 후속 범위다.

## 근거

- [Spring Boot 메일 및 제한 시간](https://docs.spring.io/spring-boot/reference/io/email.html)
- [Spring 타입 설정·Duration](https://docs.spring.io/spring-boot/reference/features/external-config.html)
- [공식 Mailpit 이미지](https://mailpit.axllent.org/docs/install/docker/), [v1.27.4 릴리스](https://github.com/axllent/mailpit/releases/tag/v1.27.4)
- [Mailpit relay](https://mailpit.axllent.org/docs/configuration/smtp-relay/), [forwarding](https://mailpit.axllent.org/docs/configuration/smtp-forward/)
- [Compose 내부 네트워크](https://docs.docker.com/reference/compose-file/networks/), [포트 목록 대체](https://docs.docker.com/reference/compose-file/merge/)
- [PostgreSQL advisory lock](https://www.postgresql.org/docs/current/functions-admin.html#FUNCTIONS-ADVISORY-LOCKS)

실행 결과와 미검증 환경은 [검증 기록](smtp-mailpit-verification.md)을 참조한다.
