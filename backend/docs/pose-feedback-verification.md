# 자세 피드백 구현·검증 기록

현재 단계는 **합성 운동 데이터로 티그리스 AI+ 백엔드 실호출 검증 완료**다. 2026-11-13 23:07 KST에 사용자가 확인한 서버 로그와 검증 스크립트 결과를 반영했다. Android 실기기 검증은 아직 수행하지 않았다. 최신 결과는 문서 끝의 “AI+ 합성 데이터 실호출 검증 — 2026-11-13 23:07 KST”를 따른다.

아래 POST/GET/V2·모의 검증 및 실연동 준비 기록은 실호출 확인 전의 이력이다. 당시의 미실행·미검증 설명과 모의 응답 예시는 해당 단계의 범위를 나타낸다.

2026-11-13 후속 요청의 기준: `feature/postgresql-team-migrations`, HEAD `870bfe0e8874f763f4bc729f6113a4cf8d38ce0e`.
이전 단계 내부 파일럿에 이어, 사용자가 API 후보 채택과 POST/GET·PostgreSQL 모의 통합 구현을 명시 승인했다. 현재 구현 계약은 `pose-feedback-handoff.md`와 `docs/api-contract.md` §46이다.

## 환경·기존 변경 보존

- OpenJDK 21.0.13, Gradle Wrapper 9.7.1, Spring Boot 4.1.1.
- 기본 JAVA_HOME 경로가 없으므로 실행 시 `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64`만 설정. Gradle/Dependency 변경 없음.
- 기존 `.env.example` 사용자 수정과 이전 내부 구현 파일을 보존. commit/push/브랜치 변경 없음.
- Android tracked 311개 SHA-256을 `/tmp/scare-android-followup-baseline.json`에 저장. 시작 시 staged/unstaged/untracked 없음. 마지막 해시·git 상태 비교도 수행. Android 수정·빌드·기기 실행 없음.

## 변경과 자동 검증 범위

- 요청 DTO의 선택 JSON 객체 `poseMeasurements`, 기존 생성자와 null/생략 호환, 측정/운동/실적/세트 메타데이터 검증.
- 기록 POST 저장과 평가 행 접수의 단일 트랜잭션. owner lock + 기존 후보 키 unique + 평가 record_id PK.
- owner GET, 과거 연결된 측정의 첫 GET 접수, 상태/점수/세트 관측/한국어 피드백 반환.
- durable worker의 60초 lease, token별 완료 검사, 최대 3회 중단 복구. 동일 worker 병행 호출에서도 한 번만 처리. 기본 운영 채점 off, 테스트에서 pilot-1 on.
- 실제 외부 호출 provider 없음. 테스트에서만 기존 AI+ 어댑터를 모의 Transport로 연결. 외부 요청의 계정 ID/기록 ID/인증 정보 제외 및 HTTP 호출 시 DB 트랜잭션 부재 확인.
- AI 자유 문장은 그대로 게시하지 않고 검증된 evidence/kind를 근거로 한국어 개선 행동을 조립.

## 실행 명령

backend 디렉터리에서:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew test --tests '*PoseFeedbackTests' --tests '*ExerciseRecordIntegrationTests' --no-daemon
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew test --tests '*PoseEvaluationIntegrationTests' --no-daemon
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew test bootJar --no-daemon
```

기존 기록+파일럿 관련 첫 실행: BUILD SUCCESSFUL (1m48s).
HTTP 통합 H2 첫 실행: BUILD SUCCESSFUL (2m03s).
이전 단계 전체 회귀 기준선: 241 tests 중 240 통과/1 opt-in PostgreSQL skip, failures/errors=0. 이전 단계의 결과 파일 충돌 실패는 동일 build 디렉터리 동시 Gradle 실행으로 발생했고 단독 재실행으로 해결했다. 이번 후속 검증의 Gradle 명령은 순서대로 실행했다.

### 통합 시나리오

`PoseEvaluationIntegrationTests`는 동일 테스트를 파일 H2와 opt-in PostgreSQL에서 실행한다. 서비스 함수를 POST/GET 대신 호출하는 테스트가 아니라, random port로 실행한 서버에 JDK HttpClient로 JWT HTTP 요청을 보낸다.

1. 합성 fixture `src/test/resources/posefeedback/squat-2x12-request.json`: 2세트 각각 12회, 총 인정 24회. 2세트 3회차 KNEE=120°, 나머지 무릎=90°. PR #63 형식 기반이며 실측 자료 아님.
2. record/job를 저장 후 rollback하고 worker를 실행해 외부 호출이 없음을 확인.
3. 같은 X-Candidate-Id/본문의 동시 POST 4개와 추가 재시도에서 같은 recordId와 평가 작업 한 건 확인.
4. 다른 계정 GET=404, 소유자 QUEUED 조회. 측정값만 달라진 재시도=409, 각도 181=400.
5. RUNNING/만료 lease를 DB에 만들어 처리 중단을 재현. worker 두 개가 병행 처리해 모의 AI 호출과 결과 각 한 번 확인.
6. AI 모의 응답은 IMPROVEMENT/evidenceIds=[s2-r3-lowest-KNEE]. 어댑터가 검증한 뒤 GET에서 READY/99점/한국어 개선 조언 확인.
7. 기존 요청에서 측정과 sessionDetails를 빼도 저장 성공, 평가 미생성, 생략/null 재시도 호환. 중간 종료는 평가 미생성, 측정이 있는데 sessionDetails가 없으면 400.
8. 서버 context를 닫고 동일 DB로 재기동. 같은 recordId GET 결과 전체 JSON 동일, POST 재시도도 같은 ID, worker 재실행으로 AI 호출이 늘지 않음.
9. cleanup은 별도 트랜잭션에서 해당 테스트 owner의 평가/기록/사용자만 정리. 기존 다른 데이터는 정리하지 않음.

실제 응답의 핵심:

```json
{
  "evaluationStatus":"READY", "score":99, "aiStatus":"READY",
  "feedback":[{
    "kind":"IMPROVEMENT", "evidenceIds":["s2-r3-lowest-KNEE"],
    "message":"2세트 3회차 최저점 무릎 각도 120.0°: 시험용 목표 범위 미달. 다음 반복에서는 무리하지 않는 범위에서 무릎을 조금 더 굽혀 보세요."
  }]
}
```

실행 중 전체 HTTP 응답은 `backend/build/pose-feedback-examples/evaluation-response.json`에 저장한다. 테스트 사용자는 합성 UUID 계정이며 실제 키/사용자 정보가 없다.

## 실제 PostgreSQL 5433 검증

- Docker container `scare-flyway-v1-check-postgres-1`, host `127.0.0.1:5433->5432`, Compose project `scare-flyway-v1-check`, volume `scare-flyway-v1-check_scare_pgdata` 확인.
- Flyway 내부 URL은 이 프로젝트 네트워크의 `postgres:5432/scare_db`. 개발 DB host 5432에 쓰거나 접속하지 않았다.
- 적용 전: flyway_schema_history version=1/success=true, exercise_records=0.
- V1 파일 수정 없음. 신규 V2만 적용: Successfully validated 2 migrations; public version 1→2; Successfully applied 1 migration.
- 서버 기동 전 별도 `flyway validate`: Successfully validated 2 migrations.

저장소 루트에서 실행:

```bash
SCARE_PG_PORT=5433 docker compose -p scare-flyway-v1-check -f compose.postgresql.yml -f compose.flyway.yml --profile migration run --rm flyway migrate
SCARE_PG_PORT=5433 docker compose -p scare-flyway-v1-check -f compose.postgresql.yml -f compose.flyway.yml --profile migration run --rm flyway validate
```

PostgreSQL 통합 실행 환경:

```text
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
SCARE_PG_VERIFY=true
DB_URL=jdbc:postgresql://localhost:5433/scare_db
DB_USERNAME=scare_user
DB_PASSWORD=<현재 로컬 .env 값, 출력하지 않음>
```

```bash
bash ./gradlew test --tests '*PoseEvaluationIntegrationTests' --no-daemon --rerun-tasks
```

테스트는 postgresql/ddl-auto=validate/server.port=0으로 기동한다. 스키마 create/drop은 하지 않고, 기존 서버를 중지하지 않는다.
첫 PostgreSQL 실행은 cleanup에서 기존 OID LOB를 트랜잭션 없이 읽어 `Large Objects may not be used in auto-commit mode` 실패. cleanup을 TransactionTemplate으로 감싸 수정 후 재실행했다. 서비스 payload 조회는 기존과 같이 트랜잭션 안에 있다. 이 실패/수정은 H2만으로 확인할 수 없었던 PostgreSQL 고유 동작이다.

## 이전 모의 검증 단계의 범위와 남은 항목

- AI+ **모의 Transport 통합**이며 실제 게이트웨이에 요청하지 않았다. 실호출/팀 모델/보관 정책/사용자 동의·철회/실계정 삭제 경합은 미검증이다. 기본 서버에는 외부 AI provider를 등록하지 않는다.
- pilot-1은 검증용이며 운영 채점 승인과 별개다. 기본 설정에서는 AWAITING_RULE_APPROVAL.
- AI만 사용자 재요청하는 POST, 영속 외부 동의 모델, 탈퇴 시 기존 기록 payload 안의 측정과 평가 데이터 물리 정리는 후속 범위다. WITHDRAWN 조회 및 늦은 worker 결과 게시는 차단한다.
- Android 실기기/서버 연동은 미실행. 실제 DTO 전송 변경은 Android 담당자가 인계 문서로 구현한다.

최종 전체 회귀·PostgreSQL 재실행 결과는 아래에 추가한다.

## 후속 통합 결과

PostgreSQL 수정 후 통합: **BUILD SUCCESSFUL (2m12s)**. 파일럿 READY/99점, s2-r3-lowest-KNEE의 한국어 개선 조언, 같은 recordId 재시작 후 동일 응답 확인. 첫 cleanup 실패에서 남은 합성 UUID(`pose-bfc98c12-79f6-4004-8be3-a2ef06ee373c`) 행만 추가 정리했다(평가 1/기록 2/계정 2). 최종 SQL: records_after=0, evaluations_after=0. Flyway history는 V1/V2 모두 success=true. 기존 개발 DB 5432 변경 없음.

최종 전체 H2 회귀 + bootJar: **BUILD SUCCESSFUL (5m43s)**. 31 suites / 242 tests, failures=0, errors=0, skipped=1 (별도 PostgreSQL 전용 opt-in 테스트). 새 HTTP 통합 테스트도 전체 H2 실행에서 통과했다. `git diff --check`, 신규 파일 whitespace 검사 및 Android 311개 SHA-256 보존 검사 통과.


## AI+ 실연동 준비 — 실호출 확인 전 이력

- 브랜치/HEAD 유지. 현재 Spring 실행 환경의 AIPLUS_API_KEY/AIPLUS_MODEL/AIPLUS_SYNTHETIC_EMAIL은 모두 미주입(값/환경 전체는 출력하지 않음). **실제 게이트웨이 호출 0건, 실제 제공자 성공/실제 AI 문장 게시/동일 ID 실조회는 미검증**이다. 합성 실호출을 일반 Gradle 테스트에 등록하지 않았다.
- 학교 가이드 HTML을 HTTPS로 읽어 POST gateway 경로/x-api-key/model/messages/stream:false/choices[0].message.content 확인. 팀 모델·한도·채팅 보관 조건은 확인되지 않았다.
- `AiPlusConfiguration`의 기본 모드는 비활성. 로컬 프로필/격리 DB/loopback/서버 key/model/지정 합성 계정/패키징된 전체 fixture 일치에서만 실제 HTTP transport를 선택한다. 실사용자 모드는 지원하지 않는다.
- `pose-ko-2.txt`에 개발 가이드 마스터와 action-only 제약을 버전 관리. 관측 사실은 서버 조립, AI 행동 문장은 검증 후 원문 보존. 반대 방향·새 세트/각도 사실·알 수 없는 ID·비정상 JSON은 READY로 대체하지 않고 INVALID_RESPONSE다.
- 자동 실HTTP transport 검증은 test-only key의 loopback HttpServer다. 이는 실제 AI+ 네트워크 검증이 아니다.
- 첫 관련 실행(`test --tests '*PoseFeedbackTests' --tests '*PoseEvaluationIntegrationTests'`): BUILD SUCCESSFUL 2m08s.
- 새 `AiPlusConnectionTests`: BUILD SUCCESSFUL 39s. 가짜 서버에서 POST 경로/테스트 키/Content-Type/model/stream/마스터 버전/최소 evidence allowlist 확인. 정상 AI 조언 원문 보존, 401/503, 모순·허위 관측, 잘못된 JSON/없는 근거 차단. 지정 외 계정/변경 fixture/대체된 score에서 외부 요청 0회. 실제 Spring provider 선택/기본 비활성/잘못된 환경의 fail-closed 확인.
- HTTP 통합을 확장해 timeout/401/모순 조언/잘못된 JSON에도 record score와 서버 99점 유지, 별도 aiStatus 실패 확인. 합성 성공 문장 `편안한 범위에서 무릎을 조금 더 굽혀 주세요.`를 같은 recordId GET에 그대로 보존하는지 검사한다.
- PostgreSQL 5433 전용 Compose와 Flyway V1/V2 validate 성공 확인, 마이그레이션 수정/추가 없음. 첫 재검증에서는 springdoc이 JsonNode를 string으로 표시해 OpenAPI 객체 assertion 실패. 기존 접근 권한은 유지하고 OpenApiCustomizer에서 객체 스키마를 보정했다. 종료 정리는 기존 트랜잭션 안에서 수행한다.
- Python `scripts/verify_ai_plus_synthetic.py` 구문 검사 통과. 이 스크립트 자체의 실제 로그인/외부 호출은 key/model 부재로 실행하지 않았다. 비밀번호와 개발 확인 코드는 getpass로 입력하고 JWT/외부 원문은 출력하지 않는다.
- Swagger 실제 경로/헤더/선택 객체 및 UI index 응답을 HTTP 통합에서 검증한다. 브라우저 수동 조작/Android 기기 검증은 미실행이다.

실행 설정·계정 생성/로그인·Swagger·전체 fixture 재현·성공 확인 신호는 [실검증 실행 문서](aiplus-synthetic-live.md)에 있다. 키·팀 허용 모델은 사용자가 Spring 환경에 주입해야 한다. 로컬 합성 실검증과 실제 사용자 동의의 활성화 경계는 분리되어 있다.

Swagger 보정 후 PostgreSQL 모의 HTTP 통합: **BUILD SUCCESSFUL (2m19s)**. 서버 점수 99와 구별 가능한 AI 작성 문장 보존, 같은 recordId 재시작 조회, 오류에도 점수 유지 및 실제 Swagger/OpenAPI 표기 검증 통과. 이 실행은 모의 provider만 사용했으며 실제 AI+ 연결 성공의 근거로 사용하지 않는다.

실연동 준비 단계 최종 전체 `test bootJar`: **BUILD SUCCESSFUL (5m51s)**. 32 suites, 246 tests, failures=0, errors=0, skipped=1 (별도 opt-in PostgreSQL 전용 테스트). 실제 gateway 호출은 포함되지 않는다. JAR 안에 합성 프로필/승인 fixture/pose-ko-2 프롬프트가 포함됨을 확인했다. 전용 DB 최종 조회 V1/V2 success=true, records_after=0, evaluations_after=0. `git diff --check`와 Android tracked 311개 해시·staged/unstaged/untracked 보존 검증 통과. 기존 사용자 변경 보존, commit/push 없음.

## AI+ 합성 데이터 실호출 검증 — 2026-11-13 23:07 KST

사용자가 합성 운동 데이터로 티그리스 AI+를 실제 호출하고 확인한 결과다. 이번 문서 갱신에서는 실호출이나 검증 스크립트를 재실행하지 않았다.

| 증거 | 확인 결과 |
| --- | --- |
| 검증 시각 | 2026-11-13 23:07 KST |
| 서버 HTTP 로그 | HTTP 200 |
| 서버 모델 | `model=gpt-6-astra` |
| 서버 프롬프트 | `prompt=pose-ko-2` |
| 서버 처리 상태 | `state=READY` |
| 검증 스크립트 AI 상태 | `aiStatus=READY` |
| 검증 스크립트 기록 일치 | `sameRecordId=true` |

합성 데이터의 백엔드 실호출과 READY 결과의 동일 recordId 조회까지 검증했다. 위 결과에는 실제 AI+ 서버 로그와 스크립트 확인이 포함되며, 앞선 모의 Transport/loopback HTTP 테스트와 구분한다. 외부 응답 원문이나 키·JWT는 문서에 기록하지 않는다.

Android 실기기에서의 측정·DTO 전송·결과 표시를 포함한 서버 연동 검증은 아직이다. 다음 단계는 Android 실기기 연동 검증이며, 실사용자 외부 전송을 위한 영속 동의·철회·삭제와 운영 채점 기준 승인은 여전히 후속 범위다. 이번 합성 실호출 성공이 해당 항목의 검증이나 승인을 의미하지 않는다.
