> 2026-11-17 회원용 티그리스 GPT 연동: [동의·피드백 API 및 실행 방법](tigris-member-feedback.ko.md), [검증 상태](tigris-feedback-report-2026-11-17.ko.md)를 확인하세요. 과거의 합성 전용/일반 회원 미구현 설명과 구분합니다.

> 2026-11-16 감사 결함 수정본: 앱과 서버를 함께 업데이트해야 합니다. Flyway V3가 추가되며 최신 인증·복구·입력 계약은 [수정 계약](audit-fix-contract.ko.md)을 확인하세요.

# 통합본 실행 안내

## 통합 범위

`S-care-main.zip`의 Android 운동 분석·관절 측정·루틴 코드를 기준으로, PostgreSQL 브랜치의
서버·스키마·마이그레이션과 SMTP 브랜치의 이메일 인증을 선별 통합했습니다.
PostgreSQL 브랜치의 Android 파일을 덮어쓰면 메인의 측정·루틴 기능 일부가 사라지므로 덮어쓰지 않았습니다.

```text
Android 운동 종료 → 목표·세트별 실제 수행·완료 사유(sessionDetails)
                  + 반복별 선택 각도 / 플랭크 세트별 각도 범위(poseMeasurements)
 → JWT 인증된 POST /api/v1/exercise-records → PostgreSQL exercise_records.payload
 → 상세 GET /api/v1/exercise-records/{recordId} → 세트·반복별 각도 표시
```

영상·프레임·원본 랜드마크 시퀀스는 전송하지 않습니다. 목록에서는 세트 요약만 받고 상세 각도는 기록을 열 때 조회합니다.

## Docker로 실행

전달받은 디버그 APK·서버 JAR·검증 파일의 용도는 [통합 보고서](integration-report.ko.md)의 전달 파일 항목을 확인합니다.

Docker Desktop의 Linux 컨테이너 환경에서 프로젝트 루트의 PowerShell로 실행합니다.

```powershell
.\tools\initialize-local.ps1
docker compose up -d --build
docker compose logs --tail=100 backend
```

초기화 스크립트가 DB 비밀번호와 256비트 JWT 키를 무작위 생성해 루트 `.env`에 저장합니다.
기존 `.env`는 유지합니다. PowerShell 실행 정책으로 차단되면 파일을 확인한 뒤
`powershell -ExecutionPolicy Bypass -File .\tools\initialize-local.ps1`로 이 파일만 실행할 수 있습니다.

| 주소 | 용도 |
| --- | --- |
| `http://localhost:8080/swagger-ui/index.html` | API 문서·실행 |
| `http://localhost:8025` | Mailpit 인증 메일 수신함 |
| `localhost:5432` | 개발용 PostgreSQL |

DB명은 `scare_db`, 사용자는 `scare_user`입니다. 포트 충돌 시 `.env`의 `SCARE_PG_PORT` 또는
`SCARE_API_PORT`를 바꾸고 다시 실행합니다. Docker 내부 DB 주소는 유지합니다.
첫 서버 실행 시 Flyway V1/V2/V3가 빈 DB에 적용되며 Hibernate는 `validate`로 매핑을 확인합니다.
마이그레이션 SQL은 `database/migrations` 한 곳에서 관리하고 Gradle이 JAR에 포함합니다.

```powershell
# 중지·재시작 후에도 PostgreSQL 볼륨은 유지됩니다.
docker compose down
docker compose up -d
```

`docker compose down -v`는 DB 볼륨까지 지우므로 데이터 보존 시 사용하지 않습니다.
DB는 Docker의 `scare_pgdata` 볼륨에 저장되며 소스 ZIP에는 포함되지 않습니다. 다른 PC로 옮길 때 DB도 별도 백업합니다.

## IntelliJ / Gradle로 서버 실행

Java 21을 준비하고 프로젝트 루트에서 실행합니다. 이 경우 Docker의 backend 서비스는 함께 실행하지 않습니다.

```powershell
.\tools\initialize-local.ps1
docker compose up -d postgres mailpit
.\tools\run-backend.ps1
```

스크립트가 루트 `.env`를 환경변수로 읽습니다. Spring Boot 자체는 `.env`를 자동으로 읽지 않습니다.
IntelliJ에서 직접 실행하면 다음 환경변수를 지정합니다. 기존 PostgreSQL 인스턴스도 접속 정보를 맞춰 사용할 수 있습니다.

```text
SPRING_PROFILES_ACTIVE=postgresql,mailpit-demo
DB_URL=jdbc:postgresql://127.0.0.1:5432/scare_db
DB_USERNAME=scare_user
DB_PASSWORD=<.env의 POSTGRES_PASSWORD>
JWT_SECRET=<.env의 JWT_SECRET>
MAILPIT_HOST=127.0.0.1
```

PostgreSQL 연결 실패 시 H2로 자동 전환하지 않습니다. H2는 일반 회귀 테스트에 명시적으로 선택됩니다.

## 이메일 인증

기본 `mailpit-demo`는 SMTP 프로토콜을 사용하지만 메일은 로컬 Mailpit에만 보관합니다.
앱에서 인증 메일을 요청한 뒤 `http://localhost:8025`에서 6자리 코드를 확인해 입력하고 회원가입합니다.
기본 유효시간은 5분, 재발송 대기시간은 60초이며 인증 코드는 재사용할 수 없습니다.
SMTP 실패 시 새 코드와 대기시간을 저장하지 않으며 인증 코드를 서버 로그에 출력하지 않습니다.

실제 외부 수신함으로 발송하려면 루트 `.env`를 설정하고 서버를 다시 시작합니다.

```dotenv
SPRING_PROFILES_ACTIVE=postgresql,smtp
SMTP_HOST=<제공업체 SMTP 호스트>
SMTP_PORT=587
SMTP_USERNAME=<SMTP 계정>
SMTP_PASSWORD=<비밀번호 또는 앱 비밀번호>
SMTP_FROM=<허용된 발신 주소>
```

```powershell
docker compose up -d --force-recreate backend
```

기본 연결은 인증·STARTTLS를 사용합니다. 465번 암시적 TLS는 `SMTP_STARTTLS=false`, `SMTP_SSL=true`로 지정할 수 있습니다.
SMTP 사용 허용·발신 주소·앱 비밀번호는 메일 제공업체에서 준비합니다. 자격 증명은 Git·ZIP·Android 코드에 넣지 않습니다.

## Android 앱 연결

Android Studio에서 `android` 폴더를 엽니다. Java 21과 Android SDK 37이 필요합니다.
Android 에뮬레이터에서는 다음처럼 PC의 서버 주소를 지정해 빌드합니다.

```powershell
cd android
.\gradlew.bat testDebugUnitTest assembleDebug -PSCARE_BACKEND_BASE_URL=http://10.0.2.2:8080
```

USB 실기기에서는 `adb reverse tcp:8080 tcp:8080`을 실행하고 빌드 주소를 `http://127.0.0.1:8080`으로 지정합니다.
설치는 `adb install -r .\app\build\outputs\apk\debug\app-debug.apk`로 실행할 수 있습니다.
서버 포트를 바꾸었다면 빌드 URL과 reverse 포트도 맞춥니다.
디버그 앱은 `10.0.2.2`, `127.0.0.1`, `localhost`만 HTTP로 허용합니다. 릴리스 앱에는 신뢰할 수 있는 HTTPS 주소가 필요합니다.
주소를 지정하지 않은 빌드는 서버 연결이 설정되지 않은 상태로 표시합니다.

로그인 세션은 메인의 메모리 저장 방식을 유지합니다. 앱 완전 종료 후 다시 로그인하면 저장 기록을 서버에서 조회합니다.
자동 로그인 유지 기능과 DB 데이터 보존은 별개입니다.

## 기존 데이터와 점수

이미 종료된 H2 인메모리 서버의 데이터는 소스 ZIP에서 복구할 수 없습니다.
아직 실행 중인 H2에 보존할 데이터가 있다면 서버 종료 전에 별도 내보내기가 필요합니다.
기존 기록에 저장되지 않았던 각도 데이터는 소급 생성하지 않으며, 새 버전으로 저장한 기록부터 상세 측정값이 보존됩니다.

V1/V2는 빈 PostgreSQL DB용입니다. 이미 테이블이 있는데 Flyway 이력이 없다면 자동 baseline을 하지 않고 기동이 중단됩니다.
기존 DB는 먼저 백업하고 실제 스키마와 migration을 비교해 올바른 baseline을 별도 결정합니다.
실데이터에 `ddl-auto=create-drop`을 사용하거나 기존 V1/V2 SQL을 수정하지 않습니다.

분석기·운동 임계값은 메인 그대로 유지했습니다. PostgreSQL 브랜치의 시험용 채점 모듈도 보존했습니다.
서버 실험 채점은 기본 비활성(`pose.evaluation.pilot-enabled=false`)이며 점수나 AI 문장을 임의로 만들지 않습니다.
점수가 없는 기록은 각도·수행량을 표시하고 점수는 비워 둡니다. 실기기 카메라 인식과 음성 코칭은 별도 확인이 필요합니다.

## 검증 재실행

```powershell
cd backend
.\gradlew.bat test bootJar
cd ..
python backend/scripts/verify_integrated.py --pg-bin "C:\Program Files\PostgreSQL\17\bin"
```

두 번째 명령은 Python과 PostgreSQL 바이너리가 필요합니다. 독립 클러스터·로컬 SMTP 서버를 생성하고 종료합니다.
기존 DB에는 접속하지 않으며 외부 메일을 보내지 않습니다. 회원가입·저장·중복 방지·소유권·재시작 후 상세 복원을 검사하고
`.build-tools/integration/<실행 ID>/result.json`에 결과를 남깁니다.

설정 참고: [Spring Boot DB 초기화](https://docs.spring.io/spring-boot/how-to/data-initialization.html),
[Spring Boot SMTP](https://docs.spring.io/spring-boot/reference/io/email.html).
