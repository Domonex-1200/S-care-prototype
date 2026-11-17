# AI+ 로컬 합성 실연동 실행

현재 구현은 **실제 게이트웨이를 호출할 수 있는 연결 코드**이며 기본값은 비활성이다. 이번 세션에서는 AIPLUS_API_KEY/AIPLUS_MODEL이 실행 환경에 없어 실제 게이트웨이 요청을 하지 않았다. 실제 연결 성공·실제 AI 문장 게시·동일 recordId 조회의 세 조건을 아직 확인한 것으로 보고하지 않는다.

## 활성화 경계

| 설정 | 기본값 / 의미 |
| --- | --- |
| `POSE_AI_MODE` (`pose.ai.mode`) | 미설정: 제공자 없음, 외부 전송 없음. 로컬 명시값은 `synthetic-live` |
| `SPRING_PROFILES_ACTIVE` | 실검증 시 `postgresql,aiplus-synthetic` 두 프로필 필요 |
| `AIPLUS_API_KEY` | 기본 없음. Spring 프로세스 환경에서만 읽음. Swagger/JWT 필드에 넣지 않음 |
| `AIPLUS_MODEL` | 기본 없음. 팀 계정에서 허용된 모델명을 운영자가 지정. 임의 기본 모델을 선택하지 않음 |
| `AIPLUS_SYNTHETIC_EMAIL` | 기본 없음. `aiplus-synthetic-<label>@example.com` 형식의 별도 합성 계정 |
| `DB_URL` | 정확히 `jdbc:postgresql://localhost:5433/scare_db` 필요. 개발 5432 금지 |
| `DB_USERNAME`, `DB_PASSWORD` | 검증 DB의 기존 로컬 값 |
| `SCARE_SYNTHETIC_PORT` | `aiplus-synthetic`에서 기본 18081. 다른 서버를 중지하지 않고 빈 포트 선택 가능 |
| `server.address` | 합성 프로필에서 127.0.0.1, 이 바인딩이 아니면 제공자 비활성 |
| `pose.evaluation.pilot-enabled` | 기본 false; 합성 프로필에서만 true |

키/모델/합성 계정 설정 또는 격리·프로필 조건이 빠지면 제공자는 외부 호출 대신 `CONFIGURATION_ERROR`를 반환하고 기록 API는 동작한다. 잘못된 프로필에 단지 키만 넣어도 외부 제공자가 활성화되지 않는다. 프로필만 켜고 `POSE_AI_MODE`를 설정하지 않으면 제공자가 없고 NO_CONSENT다.

서버가 기록 owner의 현재 ACTIVE 상태와 지정 이메일을 읽고 **패키징된 전체 승인 fixture와 DTO가 일치하는지** 확인한다. 채점 근거도 승인 fixture로 재계산해 비교한다. 다른 계정/값이 바뀐 fixture/다른 운동은 SYNTHETIC_SCOPE_DENIED로 차단하며 외부 요청이 없다. 계정/작업 상태와 lease token은 worker 완료 저장에서도 재검사한다.

이 경로는 합성 테스트만 허용하며 실사용자 동의 우회 기능이 아니다. **실사용자 외부 전송 모드는 구현/활성화하지 않았다.** 영속 동의·철회·삭제·늦은 응답 차단이 연결되기 전에는 지원할 수 없다. root `.env`는 Docker Compose 치환용이다. Spring은 이를 자동으로 읽지 않는다. IntelliJ 환경변수 또는 java/Gradle을 시작하는 WSL 프로세스 환경에 별도로 주입해야 한다.

## 키 없는 자동 검증

backend에서 실행한다. 실제 키가 있어도 기본 테스트는 모의 제공자/테스트 키의 loopback HTTP 서버만 사용한다. 일반 Gradle test에는 실호출을 등록하지 않았다.

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew test bootJar --no-daemon
```

핵심 테스트: `AiPlusConnectionTests`(transport/설정/합성 제한/반대 조언), `PoseFeedbackTests`(순수 채점/응답 검증), `PoseEvaluationIntegrationTests`(POST→worker→같은 ID GET/동시 저장/재시작/오류/Swagger).

PostgreSQL 모의 통합은 기존 전용 검증 DB에서 V1/V2를 validate한 뒤 `SCARE_PG_VERIFY=true`와 DB 환경을 설정하여 실행한다:

```bash
bash ./gradlew test --tests '*PoseEvaluationIntegrationTests' --no-daemon --rerun-tasks
```

## 키 설정 후 실제 HTTP 재현

기존 전용 Compose `scare-flyway-v1-check`가 127.0.0.1:5433인지 먼저 확인하고 `flyway validate`만 수행한다. V1/V2 변경·개발 5432 마이그레이션은 하지 않는다. 서버 schema는 ddl-auto=validate다.

WSL의 별도 서버 터미널에서 backend 디렉터리 기준:

```bash
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export SPRING_PROFILES_ACTIVE=postgresql,aiplus-synthetic
export POSE_AI_MODE=synthetic-live
export AIPLUS_MODEL='<팀 계정에서 확인한 모델명>'
export AIPLUS_SYNTHETIC_EMAIL='aiplus-synthetic-local-check@example.com'
export DB_URL='jdbc:postgresql://localhost:5433/scare_db'
export DB_USERNAME='scare_user'
read -rsp 'AI+ key: ' AIPLUS_API_KEY
export AIPLUS_API_KEY
read -rsp '검증 DB password: ' DB_PASSWORD
export DB_PASSWORD
java -jar build/libs/backend-0.0.1-SNAPSHOT.jar
```

비밀을 shell 명령 인자로 직접 쓰거나 `.env.example`에 채우지 않는다. IntelliJ에서는 위 환경변수를 Run Configuration에 설정한다. 실행 프로필/포트를 변경하면 실제 Swagger 주소도 그 포트를 사용한다. 시작 로그에서 aiplus-synthetic/postgresql 프로필인지 확인하고, CONFIGURATION_ERROR 경고가 없어야 한다. 이 bootJar에는 테스트용 모의 제공자가 포함되지 않는다.

다른 터미널에서 같은 합성 이메일/포트를 설정한다. 이 터미널에는 티그리스 키가 필요 없다:

```bash
export AIPLUS_SYNTHETIC_EMAIL='aiplus-synthetic-local-check@example.com'
python3 scripts/verify_ai_plus_synthetic.py --register
```

`--register`는 최초 계정에만 사용한다. 기존 개발용 email/send-code → email/verify-code → signup 흐름을 이용하며 코드/비밀번호는 숨김 입력한다. 개발 확인 코드는 현재 기존 AuthService의 서버 콘솔에서 확인하는 방식이고 실제 이메일 전달을 구현한 기능은 아니다. 이미 만든 합성 계정이면 `--register` 없이 실행한다. 비밀번호는 S-care 합성 계정 비밀번호이며 AI+ 키가 아니다.

스크립트는 실제 `/api/v1/auth/login` 응답 JWT를 메모리에 보관한 뒤 전체 `src/test/resources/posefeedback/squat-2x12-request.json`을 **새 X-Candidate-Id**로 한 번 POST하고 최대 90초간 같은 recordId GET을 조회한다. 이전 모의 결과를 재사용하지 않는다. 기록은 검증 DB에 남으므로 기존 후보 재전송과 별개로 매번 새 실행은 새 기록을 만든다. 자동 외부 재시도나 AI 재요청은 없다.

## Swagger로 같은 작업

- 기본 합성 서버: `http://127.0.0.1:18081/swagger-ui/index.html` (또는 `/swagger-ui.html` 리다이렉트).
- OpenAPI: `http://127.0.0.1:18081/v3/api-docs`. 기존 SecurityConfig는 이 경로를 공개하고 있고 이번에 권한을 변경하지 않았다.
- 로그인: `POST /api/v1/auth/login`, body `{"email":"<합성 계정>","password":"<S-care 계정 비밀번호>"}`.
- 로그인 응답 accessToken만 Swagger Authorize의 bearerAuth에 넣는다. **티그리스 x-api-key는 넣지 않는다.**
- POST `/api/v1/exercise-records`: X-Candidate-Id를 새 UUID 기반 값으로 넣고 전체 fixture를 붙인다. poseMeasurements는 객체이고 sessionDetails가 동반된다.
- 201 응답 recordId로 GET `/api/v1/exercise-records/{recordId}/pose-evaluation`을 재조회한다.
- OpenAPI의 선택 poseMeasurements 객체, X-Candidate-Id 헤더, 평가 GET, Swagger index가 실제로 제공되는지 자동 HTTP 통합에서도 검증한다. UI에 전체 24회 기본 예제를 자동 주입하지는 않는다. 파일의 전체 JSON을 붙인다.

## 성공 신호와 문장 검증

세 조건을 모두 확인한다:

1. bootJar 서버에서 **실제 AI+ HTTP status=200 + 제공자 x-request-id(없으면 unavailable)** 로그. URL은 고정 HTTPS 게이트웨이이며 사용자 URL 설정은 없다.
2. `AI+ model=<활성 모델> prompt=pose-ko-2 state=READY` 로그와 GET의 aiStatus=READY. HTTP 200이어도 문장 검증에 실패하면 INVALID_RESPONSE이므로 성공으로 집계하지 않는다.
3. 같은 recordId GET의 score=99 및 feedback에서 s2-r3-lowest-KNEE와 “2세트 3회차 최저점 무릎 각도 120.0°” 사실 + AI가 작성한 더 굽히기 행동 문장이 함께 존재한다. 클라이언트는 원문 전체를 로그에 덤프하지 않고 sameRecordId/상태만 출력한다.

프롬프트 `pose-ko-2`는 개발 가이드 §5 마스터를 리소스로 보존하고, 관측 문장은 서버가 조립하므로 AI에는 **행동 조언만** 반환하도록 추가 제한한다. 우선순위가 높은 개선 근거 최대 3개와 강점 최대 2개만 외부로 전송한다. 원본 운동 JSON·계정/기록 ID·JWT·좌표·프레임은 보내지 않는다.

각 근거의 `actionConstraint`에 허용된 방향/부위를 넣고, 서버는 단일 evidenceId·kind·관측 방향과 제한된 문법을 모두 확인한다. 예: KNEE=120°에서 “무릎을 조금 더 굽혀”와 선택 접두어/보세요·주세요만 허용한다. 숫자·새 사실·반대 방향·추가 문장은 거부한다. 허용 문장은 **그대로** facts 뒤에 보존한다. 기존 서버 고정 조언을 AI 성공으로 대체하지 않는다. 문법 밖의 타당한 문장도 보수적으로 거부될 수 있다. 유효한 조언이 하나도 없으면 INVALID_RESPONSE/feedback=[]이며 서버 점수/기록은 남는다. AI summary는 자유 관측 주장을 게시하지 않고 서버 안내문을 사용한다.

로그는 HTTP 상태/정제된 제공자 요청 ID/모델/프롬프트 버전/상태만 남긴다. 키·JWT·요청/응답 본문·개인별 각도는 로그에 남기지 않는다. 합성 관측의 실제 GET 내용은 사용자 화면에서만 확인하고 문서에 원본 외부 응답을 붙이지 않는다. 일반 채팅 보관·삭제 정책과 팀별 모델·한도·구조화 출력 지원은 이 호출 계약만으로 확인되지 않았다. `store:false`를 채팅 미보관 보장으로 사용하지 않는다.

## 상태별 확인

- QUEUED→RUNNING: 화면 표시 중 2초 간격 폴링. RUNNING에서 서버 점수가 이미 있을 수 있고 aiStatus=PENDING이다.
- READY + READY: 서버 평가 및 검증된 AI 조언 완료.
- READY + EXTERNAL_FAILURE: timeout/401/외부 장애. 기록/99점 유지. HTTP 로그로 인증 오류와 네트워크 오류 구분.
- READY + INVALID_RESPONSE: 실제 응답이 왔어도 검증된 조언 없음. 외부 연결 성공과 게시 성공을 구분.
- READY + CONFIGURATION_ERROR: 활성화 조건 또는 서버 키/모델 설정 누락.
- READY + SYNTHETIC_SCOPE_DENIED: 다른 계정/다른 fixture/근거 대체 시도. 외부 호출 없음.
- READY + NO_CONSENT: 기본 비활성 서버. 제공자 없음.
- AWAITING_RULE_APPROVAL + NOT_REQUESTED: 파일럿 off, score=null.
- 그 밖의 INSUFFICIENT_MEASUREMENTS/NOT_APPLICABLE/FAILED/CANCELLED 및 모든 terminal 상태/401·403·404/화면 이탈에서는 폴링 중지.

90초 클라이언트 대기 종료는 서버 작업 취소가 아니다. worker는 DB lease/계정/작업 token 검증을 유지한다. 실제 사용자용 영속 동의·철회·삭제는 여전히 후속 구현이며, 이 로컬 합성 모드로 우회해서 켜지 않는다.
