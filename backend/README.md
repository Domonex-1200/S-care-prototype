> 2026-11-16 통합본: 기본 DB는 PostgreSQL, 마이그레이션은 Flyway, 로컬 메일은 Mailpit입니다. 최신 실행 방법과 추가 계약은 [통합 안내](../docs/integration-guide.ko.md)를 참고하세요. 아래의 이전 H2 기본값·DBMS TBD 설명은 과거 상태입니다.

# Backend DB 프로필 실행·검증 안내

이번 변경은 MySQL/PostgreSQL **연결 준비**다. 최종 DBMS·버전, Migration 도구와 운영 지원은 DB 담당자 제안 후 팀 결정(TBD)이다. 공통 JPA Entity/Service/Controller와 기존 API를 재사용한다.

## 설정과 DDL 정책

| 프로필 | 접속 | dialect | DDL | 데이터 보존 |
| --- | --- | --- | --- | --- |
| 기본값 / `h2` | 기존 `jdbc:h2:mem:testdb`, `sa`, 빈 비밀번호 | H2 | `update` | 프로세스 종료 시 소실 |
| `mysql` | `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` 필수 | MySQL | `validate` | 외부 DB의 구성에 따름, 재시작 보존 미검증 |
| `postgresql` | 같은 환경변수 필수 | PostgreSQL | `validate` | 외부 DB의 구성에 따름, 재시작 보존 미검증 |

세 프로필 중 **하나만** 사용한다. 공통 설정에는 H2 접속 정보가 없으며, H2 콘솔 비활성·SQL 스크립트 초기화 `never`·JDBC 시간대 `UTC`를 사용한다. 외부 프로필은 SQL 출력도 끈다. 외부 DB의 스키마가 없거나 매핑과 다르면 기동이 실패하는 것이 정상이다. `update/create/create-drop`으로 바꾸어 공유 DB를 초기화하지 않는다. 환경변수·명령행·IDE의 상위 우선순위 설정이 파일을 덮어쓸 수 있으므로 실행 환경에서도 DDL override를 두지 않는다. 배포 계정의 DDL 권한 제한은 DB 담당자의 별도 작업이다.

일반 `test` 작업은 `h2` 프로필을 강제하여 셸의 외부 DB 프로필을 사용하지 않는다. 별도 `dbMappingTest`만 아래 동의 절차 후 테스트 JVM에서 `create-drop`을 적용한다. 일반 기동 프로필에는 파괴적 DDL 옵션이나 DDL 환경변수 기본값을 두지 않았다.

## 실행

Java 21과 저장소의 Gradle Wrapper를 사용한다. Linux/WSL에서 `JAVA_HOME`이 Windows 경로로 남아 있으면 실제 Linux JDK 경로로 지정한다. Windows에서는 `bash ./gradlew` 대신 `gradlew.bat`를 사용한다.

```bash
# backend 디렉터리, 기존 H2 실행
bash ./gradlew bootRun
# 전체 H2 회귀 테스트 및 실행 jar
bash ./gradlew clean test bootJar
```

[.env.example](.env.example)은 비밀값 없는 참고 파일이며 Spring Boot가 자동으로 읽지 않는다. 필요한 값을 IDE 환경 설정이나 셸에 넣는다. 접속 URL에 비밀번호를 넣지 않는다.

```bash
export SPRING_PROFILES_ACTIVE=mysql
export DB_URL='jdbc:mysql://127.0.0.1:13306/scare_profile_check?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&characterEncoding=UTF-8'
export DB_USERNAME=scare_check
read -r -s -p 'DB password: ' DB_PASSWORD
export DB_PASSWORD
# PostgreSQL 사용 시 위 프로필·URL을 다음으로 교체
# export SPRING_PROFILES_ACTIVE=postgresql
# export DB_URL='jdbc:postgresql://127.0.0.1:15432/scare_profile_check'
bash ./gradlew bootRun
```

JDBC UTC 설정은 `Instant` 저장/조회에 적용한다. 기존 감사 필드 `BaseTimeEntity.createdAt/updatedAt`는 `LocalDateTime`이며 시간대 정보를 담지 않는다. 감사 시각까지 UTC로 운영하려면 JVM 시간대도 UTC로 맞춘다(예: `JAVA_TOOL_OPTIONS=-Duser.timezone=UTC`). 기존 감사 데이터에 임의 시간대 변환은 적용하지 않았다. MySQL 예시는 연결 세션도 UTC로 맞춘다. UTF-8 DB 및 MySQL `utf8mb4` 문자셋을 준비한다.

## 격리 DB에서 실행하는 매핑·API 검증

**전용 폐기 가능한 빈 DB만 사용한다.** `dbMappingTest`는 테스트 시작/종료 시 현재 Entity 테이블을 생성/삭제하며, `ExerciseRecordIntegrationTests`도 실행한다. 실제 서비스/공유/운영 DB를 지정하면 안 된다. 실행할 때마다 재실행되며 자동 `test/check/build`에는 포함되지 않는다.

Docker가 있는 환경에서는 아래처럼 일시적인 DB를 준비할 수 있다. 아래 버전은 검증 환경 예시이며 최종 지원 버전 선정이 아니다. 두 컨테이너는 tmpfs를 사용하므로 재시작 보존 검증용이 아니다. 비밀번호는 셸에서 입력하고 값이 포함된 명령·로그를 공유하지 않는다.

```bash
# 위에서 설정한 DB_USERNAME/DB_PASSWORD를 이용하는 MySQL 격리 DB
export MYSQL_USER="$DB_USERNAME" MYSQL_PASSWORD="$DB_PASSWORD"
read -r -s -p 'Disposable MySQL root password: ' MYSQL_ROOT_PASSWORD
export MYSQL_ROOT_PASSWORD
docker run -d --rm --name scare-mysql-check \
  -p 127.0.0.1:13306:3306 --tmpfs /var/lib/mysql \
  -e MYSQL_DATABASE=scare_profile_check -e MYSQL_USER -e MYSQL_PASSWORD -e MYSQL_ROOT_PASSWORD \
  mysql:8.4 --character-set-server=utf8mb4 --collation-server=utf8mb4_bin

# PostgreSQL 격리 DB (DB_URL도 PostgreSQL 예시로 바꾼 뒤 테스트)
export POSTGRES_USER="$DB_USERNAME" POSTGRES_PASSWORD="$DB_PASSWORD"
docker run -d --rm --name scare-postgresql-check \
  -p 127.0.0.1:15432:5432 --tmpfs /var/lib/postgresql/data \
  -e POSTGRES_DB=scare_profile_check -e POSTGRES_USER -e POSTGRES_PASSWORD \
  postgres:17
```

DB가 연결을 받을 준비가 된 다음 아래를 실행한다. `DB_TEST_PROFILE`은 환경에 따라 `mysql` 또는 `postgresql`을 지정한다. DB 접속 환경변수는 위와 동일하다.

```bash
DB_TEST_PROFILE=mysql DB_TEST_ALLOW_SCHEMA_CREATE=true bash ./gradlew dbMappingTest
# PostgreSQL URL/사용자/비밀번호로 교체 후
DB_TEST_PROFILE=postgresql DB_TEST_ALLOW_SCHEMA_CREATE=true bash ./gradlew dbMappingTest
```

`DB_TEST_PROFILE`이 없거나 값이 틀리면, 또는 `DB_TEST_ALLOW_SCHEMA_CREATE=true`가 없으면 테스트 JVM을 실행하지 않는다. H2 호환 모드를 실제 MySQL/PostgreSQL 검증으로 사용하지 않는다. 테스트 결과는 `build/reports/tests/dbMappingTest/index.html`과 `build/test-results/dbMappingTest/`에 남는다. 필요한 결과를 보관한 뒤 다음 실행을 수행한다. 사용한 컨테이너는 `docker stop scare-mysql-check` / `docker stop scare-postgresql-check`로 종료한다.

검증 범위:

- 기존 네 Entity(User, ExerciseRecord, EmailVerification, RefreshToken)의 생성·감사 필드와 `IDENTITY` ID.
- 커밋 후 새 트랜잭션에서 큰 `@Lob String` JSON payload(한글·이모지·null·0)를 동일하게 조회. 사용자 nullable 필드도 확인.
- JVM이 `Asia/Seoul`인 외부 DB 테스트에서 마이크로초 단위 UTC `Instant`를 왕복 확인.
- 기존 기록 API의 JWT/소유권·반복/플랭크 null 규칙·candidate 멱등성·동시 요청·충돌·rollback·기존 DTO 호환성 회귀 테스트.

`@Lob String`은 PostgreSQL에서 일반 `text/jsonb`와 동등하지 않다. Hibernate의 PostgreSQL LOB는 OID/large object 매핑을 사용하므로, DB 담당자는 실제 생성 타입·LOB 권한·트랜잭션 및 삭제 시 large object 정리 정책을 검토해야 한다. 이번에는 기존 Entity 매핑을 변경하지 않았다. MySQL에서도 실제 컬럼 타입·길이·문자셋·collation과 candidate 대소문자 의미를 확인해야 한다. 근거: [Hibernate PostgreSQL dialect](https://github.com/hibernate/hibernate-orm/blob/main/hibernate-core/src/main/java/org/hibernate/dialect/PostgreSQLDialect.java), [Hibernate 타입·시간대 안내](https://docs.hibernate.org/orm/7.2/userguide/html_single/). 자동 스키마 정책은 [Spring Boot DB 초기화 안내](https://docs.spring.io/spring-boot/how-to/data-initialization.html)를 참고한다.

## API 및 Android 인계

신규 endpoint/DTO와 공통 계약 변경은 없다. Android의 `ExerciseRecordApi`와 `ExerciseRecordMapper`가 쓰는 `/api/v1/exercise-records`, `X-Candidate-Id`, `Instant`/ms, `null`과 `0` 의미를 보존한다. 환경별 Backend 주소·HTTPS를 제외한 앱 변경은 필요하지 않다. 기존 생성 요청 예시:

```http
POST /api/v1/exercise-records
Authorization: Bearer <access-token>
X-Candidate-Id: example-candidate-001
Content-Type: application/json

{"exerciseType":"SQUAT","startedAt":"2026-11-09T09:00:00Z","endedAt":"2026-11-09T09:02:00Z","durationMs":120000,"repetitionCount":10,"holdDurationMs":null,"score":null,"feedbackCodes":[]}
```

기존 `201` 응답 형태(값은 예시이며 실제 호출 결과 아님):

```json
{"recordId":1,"exerciseType":"SQUAT","startedAt":"2026-11-09T09:00:00Z","endedAt":"2026-11-09T09:02:00Z","durationMs":120000,"repetitionCount":10,"holdDurationMs":null,"score":null,"feedbackCodes":[],"createdAt":"2026-11-09T09:02:01Z"}
```

## 남은 의존성

이번 작업은 Master Prompt의 P1 중 두 DB 연결 준비에 한정된다. P0/P1/P2 우선순위와 정책 1~35를 변경하지 않는다. 루틴·기기 전환 및 관련 필수 테스트는 이번 변경으로 구현·검증되지 않는다.

| 항목 | 상태 / 다음 담당 작업 |
| --- | --- |
| H2 보존·외부 프로필·드라이버·비밀값 분리·안전한 기본 DDL | 구현, 실행 검증 결과는 아래 보고서 참조 |
| 두 DB의 실제 연결·매핑 | 환경별 결과를 별도로 기록. 드라이버 로딩 성공은 연결 성공이 아님 |
| DBMS/버전 선정 | DB 담당자 비교·제안 후 팀 결정 |
| 스키마·제약·인덱스·LOB 정책·migration 도구/스크립트 | DB 담당자와 협의, 미완료 |
| 외부 DB 재시작 보존·잠금/제약 경합·다중 서버·백업/복구 | 별도 실제 DB 검증 필요 |
| 운영 연동 | 접속 URL(비밀값 제외), 선정 버전, secret 주입 경로, TLS·권한, 사전 생성된 검토 스키마 필요 |

실행 증거·변경 파일·PR 초안은 [DB 프로필 검증 보고서](docs/db-profiles-verification.md)에 기록한다. 저장소 루트 README의 MySQL 수동 설정 예시는 과거 이력이며, 이 브랜치에서 새로 준비한 프로필 실행에는 이 안내를 따른다.

## 루틴 진행 연동

항목·세트 체크포인트, 중단/재개, 부분 수행·종료 명령 및 Android Outcome/로그아웃/재전송 계약은 [루틴 진행 안내](docs/routine-progress.md), 실제 검증과 PR 초안은 [검증 보고서](docs/routine-progress-verification.md)를 참조한다. 공동 검토용 구현이며 팀 FIXED 승인 완료를 뜻하지 않는다. 수동 `dbMappingTest`에는 루틴 진행 통합 테스트도 포함한다.

## SMTP·Mailpit 시연

기본 H2/콘솔 인증 흐름을 유지하고 `mailpit-demo` 프로필에서만 SMTP와 재발송 제한을 사용한다.
실행·SSH 터널·설정·API 영향은 [SMTP·Mailpit 안내](docs/smtp-mailpit.md),
실행 결과는 [검증 기록](docs/smtp-mailpit-verification.md)을 참조한다.
