# 자세 평가 HTTP 계약 및 Android 인계

2026-11-13 후속 요청에서 API 후보를 백엔드 구현 기준으로 채택했다. Android 사전 합의를 기다리지 않고 구현·테스트하는 범위다. Android 소스/설정/빌드는 변경하거나 실행하지 않았다. 브랜치 `feature/postgresql-team-migrations`, 기준 `870bfe0`.

최신 검증 상태: **2026-11-13 23:07 KST, 합성 운동 데이터로 티그리스 AI+ 백엔드 실호출 검증 완료**. 사용자가 확인한 서버 로그는 HTTP 200, `model=gpt-6-astra`, `prompt=pose-ko-2`, `state=READY`이며, 검증 스크립트는 `aiStatus=READY`, `sameRecordId=true`를 반환했다. **Android 실기기 검증은 아직**이며 다음 검증 단계로 남아 있다. 상세 증거와 이전 모의 검증 이력은 [검증 기록](pose-feedback-verification.md)을 참조한다.

## 실제 구현된 API

| Method / URL | 결과 |
| --- | --- |
| POST `/api/v1/exercise-records` | 기존 필드 + 선택 JSON 객체 `poseMeasurements`. 기존과 같은 201/Location/ExerciseRecordResponse |
| GET `/api/v1/exercise-records/{recordId}/pose-evaluation` | 소유자에게 200 평가 상태/파일럿 점수/세트 관측/한국어 조언 |

모두 Bearer 인증과 ACTIVE 계정이 필요하다. 타인 기록/없는 기록은 404 `EXERCISE_RECORD_NOT_FOUND`, 잘못된 recordId는 400 `VALIDATION_ERROR`. 기존 기록 목록/상세 및 POST 응답 필드는 유지한다. POST 응답의 `score`는 기존 클라이언트 필드이며 서버 자세 점수로 덮어쓰지 않는다. 서버 점수는 전용 평가 GET에서 받는다.

기존 POST 및 현재 backend의 `sessionDetails` 검토 구현을 재사용했다. schema=1/goal/sets/endReason은 기존 validator로 검증한다. **측정 객체를 보내면 sessionDetails가 필요**하다. 운동 유형·측정 스키마·세트/반복 번호·인정 실적/유지 시간 일치도 검증한다. 객체 대신 JSON 문자열을 보내면 400이다.

### 실제 2세트 × 12회 입력

실행에 사용한 전체 요청: [`squat-2x12-request.json`](../src/test/resources/posefeedback/squat-2x12-request.json). PR #63 형식에 맞춘 합성 fixture이며 기기 실측이 아니다. 아래는 같은 요청의 첫 반복과 2세트 3회차를 설명하기 위한 발췌다. 실제 POST에는 fixture의 24개 반복이 모두 들어간다.

```http
POST /api/v1/exercise-records
Authorization: Bearer <access token>
X-Candidate-Id: session-immutable-candidate
Content-Type: application/json
```

```json
{
  "exerciseType":"SQUAT",
  "startedAt":"2026-11-13T01:00:00Z",
  "endedAt":"2026-11-13T01:02:00Z",
  "durationMs":120000,"repetitionCount":24,"holdDurationMs":null,
  "score":null,"feedbackCodes":[],
  "sessionDetails":{
    "schemaVersion":1,
    "goal":{"setCount":2,"repetitionsPerSet":12,"holdDurationMsPerSet":null},
    "sets":[
      {"setNumber":1,"status":"COMPLETED","repetitionCount":12,"holdDurationMs":null},
      {"setNumber":2,"status":"COMPLETED","repetitionCount":12,"holdDurationMs":null}
    ],
    "endReason":"GOAL_COMPLETED"
  },
  "poseMeasurements":{
    "schemaVersion":1,"exerciseType":"SQUAT","measurementType":"REPETITIONS",
    "sets":[
      {"setNumber":1,"repetitions":[
        {"repetitionNumber":1,"side":"LEFT","incomplete":false,"start":null,
         "lowest":{"KNEE":90,"HIP":95,"TRUNK_INCLINATION":28,"SHANK_INCLINATION":20},"end":null}
      ]},
      {"setNumber":2,"repetitions":[
        {"repetitionNumber":3,"side":"LEFT","incomplete":false,"start":null,
         "lowest":{"KNEE":120,"HIP":95,"TRUNK_INCLINATION":28,"SHANK_INCLINATION":20},"end":null}
      ]}
    ]
  }
}
```

발췌 JSON 자체도 누락 관측을 허용하는 유효한 입력이지만 세트 인정 횟수 12회에 비해 관측 행이 적으므로 점수는 null이다. 99점 결과를 재현하려면 링크한 전체 fixture를 사용한다.

Android는 `RecordSaveSnapshot.poseMeasurementsJson`을 객체로 한 번 파싱해 `poseMeasurements`에 담고, `sessionDetails`와 함께 저장 후보 확정 시 동결한다. PR #63의 `snapshot.request`만 보내는 기존 동작에는 이 확장이 아직 없다. 현재 작업 트리에는 해당 Export가 없으나 로컬 Git `243bc83`에서 확인했다.

### 저장 재시도와 원자성

- 같은 owner + X-Candidate-Id + 동일 요청은 같은 recordId를 반환한다. 저장된 요청과 객체 값으로 비교한다. 객체 키 순서는 중요하지 않고 배열 순서는 중요하다.
- `poseMeasurements` 생략/null은 같은 의미다. 측정 없는 기존 요청의 재시도는 그대로 동작한다.
- 같은 키로 측정값만 바꾸어도 409 `EXERCISE_RECORD_IDEMPOTENCY_CONFLICT`. 다른 후보 키로 무작정 재시도하지 않는다.
- 기록 payload의 측정 객체와 평가 작업은 같은 DB 트랜잭션에 저장된다. owner 쓰기 lock + 기록 owner/candidate unique, 평가 `record_id` PK가 중복을 막는다. rollback이면 두 행 모두 없다.
- 정상 완료+측정 객체가 있는 경우에만 자동 접수. 측정 없음/중간 종료는 기록은 저장하지만 평가 행은 만들지 않는다. 과거에 측정이 연결된 정상 완료 기록은 최초 평가 GET에서 접수하며 owner lock으로 중복을 막는다. 유실된 각도를 생성하지 않는다.

## 결과 조회

```http
GET /api/v1/exercise-records/123/pose-evaluation
Authorization: Bearer <access token>
```

전체 fixture + 모의 AI+의 실제 응답 중 주요 필드(가변 recordId를 123으로 표기, sets/evidence는 생략):

```json
{
  "recordId":123,
  "evaluationStatus":"READY",
  "rubricVersion":"pilot-1",
  "approval":"UNAPPROVED_PILOT",
  "score":99,
  "aiStatus":"READY",
  "promptVersion":"pose-ko-2",
  "summary":"측정된 관측값의 서버 판정을 확인해 주세요.",
  "feedback":[{
    "kind":"IMPROVEMENT",
    "evidenceIds":["s2-r3-lowest-KNEE"],
    "message":"2세트 3회차 최저점 무릎 각도 120.0°: 시험용 목표 범위 미달. 편안한 범위에서 무릎을 조금 더 굽혀 주세요."
  }]
}
```

`sets`는 setNumber/acceptedRepetitions/evaluatedRepetitions/acceptedHoldMs/score/evidence 배열이다. 예시의 1세트는 100점, 2세트는 약 97.2222점이며 전체는 모든 내부 반복 점수의 정밀도 유지 후 99점으로 표시한다. `evidence`에는 세트·반복·샘플·지표·각도 또는 범위·MET/NOT_MET/NOT_EVALUABLE·항목 점수가 있다. 유효한 빈 측정은 0점이 아니라 null이다. 세트 점수는 표시 전에 반올림하고 재집계 입력으로 쓰지 않는다.

| evaluationStatus | 의미/조회 종료 |
| --- | --- |
| QUEUED / RUNNING | 화면이 열려 있는 동안 재조회. 화면을 닫으면 재조회 중지 |
| READY | 완료. 점수/관측과 aiStatus에 맞는 결과를 표시하고 재조회 중지 |
| INSUFFICIENT_MEASUREMENTS | 측정 부족, score=null. aiStatus에 맞는 결과를 함께 표시하고 재조회 중지 |
| NOT_APPLICABLE | 측정 없음 또는 중간 종료, 평가 행 없음. aiStatus에 맞는 결과를 함께 표시하고 재조회 중지 |
| AWAITING_RULE_APPROVAL | 파일럿 설정이 꺼짐. score=null, aiStatus=NOT_REQUESTED. 결과를 표시하고 재조회 중지 |
| FAILED / CANCELLED | 평가 실패/계정 상태로 취소. aiStatus에 맞는 결과를 함께 표시하고 재조회 중지 |

aiStatus는 PENDING, READY, INSUFFICIENT_EVIDENCE, NO_CONSENT, STALE_CONSENT, EXTERNAL_FAILURE, INVALID_RESPONSE 등을 구분한다. AI 실패여도 저장된 기록과 서버 점수는 유지한다. 미동의는 0점이 아니다. 기본 서버에는 provider가 없어 NO_CONSENT다. 명시적인 로컬 aiplus-synthetic 프로필과 synthetic-live 모드에서는 지정 계정/승인 fixture에 한해 실제 provider가 선택된다. 모의 provider/HTTP 서버 검증에 이어 2026-11-13 23:07 KST 합성 데이터 실호출에서도 aiStatus=READY와 동일 recordId 조회를 확인했다. CONFIGURATION_ERROR와 SYNTHETIC_SCOPE_DENIED도 terminal AI 상태다.

운동 종료 화면과 기록 상세는 같은 recordId로 이 GET을 사용한다. 권장 폴링 간격은 2초이며 호출 간격은 클라이언트 구현값이다. 재조회 여부는 evaluationStatus를 기준으로 판단한다. QUEUED 또는 RUNNING이면 화면이 열려 있는 동안 재조회하고, READY 등 종료 상태에 도달하면 aiStatus에 맞는 결과를 표시하고 재조회를 멈춘다. 화면을 닫거나 401/403/404를 받으면 재조회를 멈춘다. 화면을 닫아 클라이언트 재조회를 멈춰도 서버 평가 작업은 취소되지 않는다. 사용자 AI 재요청 POST 후보는 이번 요청 범위에 포함하지 않아 아직 제공하지 않는다.

## 네 운동의 입력 매핑

| 운동 | 입력 및 판정 |
| --- | --- |
| SQUAT | REPETITIONS. lowest KNEE/HIP와 같은 샘플 TRUNK_INCLINATION−SHANK_INCLINATION. 부호 유지 |
| LUNGE | REPETITIONS. side가 앞다리이며 그쪽 LEFT_KNEE/RIGHT_KNEE와 HIP, TRUNK_INCLINATION. side 없으면 앞다리 추정 금지 |
| PUSH_UP | REPETITIONS. lowest ELBOW/BODY_ALIGNMENT, end ELBOW |
| PLANK | HOLD. 세트 acceptedHoldMs/measuredFrames/angleRangesDeg(ELBOW,BODY_ALIGNMENT,KNEE의 min/max). 인정 유지 시간은 sessionDetails와 일치 |

측정 객체는 최대 256KiB, 100세트/2000 반복 행. 번호는 양수·증가 순서이고 세트/반복 번호는 해당 기록의 실적을 넘을 수 없다. 각도는 도, 내각/기울기는 0~180, min<=max. 알 수 없는 운동/지표/side·비수치·범위 오류는 400 VALIDATION_ERROR. null/incomplete는 관측 부족으로 보존하며 빠진 값을 복원하지 않는다.

PLANK 표시는 **“측정된 유효 구간 기준”**으로 제한한다. 세트의 인정 유지시간/각도 범위를 보여준다. 프레임 수로 이탈 시간·정상 비율이나 제외 구간, 각도 동시성을 추정하지 않는다.

## 서버 설정과 데이터 운영

- `pose.evaluation.pilot-enabled=false` 기본값. 이번 검증은 true로 설정. pilot-1은 승인된 운영 자세 기준이 아니다. 기존 score와 분리했다.
- `pose.evaluation.scheduler-enabled=true`, `pose.evaluation.poll-ms=2000` 기본값. 통합 테스트는 scheduler=false로 두고 동일 worker를 명시 실행해 중단·동시 실행을 재현한다.
- DB 작업 lease 60초, 재접수 최대 3회. 결과 쓰기 시 현재 token과 계정 상태를 검사한다. AI HTTP는 트랜잭션 밖. 실제 외부 호출 exactly-once는 보장하지 않는다. terminal AI 오류의 자동 HTTP 재시도는 없다.
- V2 `pose_evaluations`에 작업/점수/피드백을 영속 저장한다. 측정 JSON은 기존 불변 기록 payload에 연결한다. V1 수정 없음. PostgreSQL 프로필은 ddl-auto=validate. H2 기본 경로 유지.
- 실제 외부 AI 동의 저장·철회·계정 삭제 시 신규 데이터 정리, AI만 사용자 재요청하는 기능은 후속 범위다. 실사용자 provider는 없으며 합성 실검증 provider는 격리 DB/지정 계정/고정 fixture에 제한된다. WITHDRAWN 계정은 평가 조회/작업 완료 게시를 차단한다.
- AI 자유 문장·summary는 ID만으로 진실성을 보장할 수 없어 직접 게시하지 않는다. 응답 kind/evidenceIds와 행동 방향/부위/제한 문법을 검증한 뒤 서버 관측 사실에 **AI 행동 조언 원문**을 붙인다. 문장이 검증되지 않으면 INVALID_RESPONSE이며 서버 고정 조언으로 AI 성공을 대신하지 않는다. 진단/미관측 주장을 추가하지 않는다.

검증 명령과 실제 결과는 [검증 기록](pose-feedback-verification.md)을 참조한다.

## 실제 AI+ 로컬 연결 (pose-ko-2)

프로필/환경변수/Swagger 로그인·전체 fixture 재현 및 성공 판정은 [실검증 실행 문서](aiplus-synthetic-live.md)를 따른다. 해당 문서의 키·모델 부재로 실호출을 하지 않았다는 설명은 준비 단계의 이력이다. 최신 실호출 결과는 이 문서 상단과 [검증 기록](pose-feedback-verification.md)의 2026-11-13 23:07 KST 항목을 기준으로 한다. 기본 주소는 `http://127.0.0.1:18081/swagger-ui/index.html`, 로그인은 `POST /api/v1/auth/login`이다. Swagger에는 S-care JWT만 넣고 AI+ key는 Spring 환경에만 주입한다. 합성 데이터의 백엔드 실호출은 검증했으며 Android 실기기 연동은 아직 검증하지 않았다.

상태별 주요 JSON(세트/피드백 생략):

```json
{"recordId":123,"evaluationStatus":"RUNNING","score":99,"aiStatus":"PENDING","promptVersion":"pose-ko-2"}
```

```json
{"recordId":123,"evaluationStatus":"READY","score":99,"aiStatus":"EXTERNAL_FAILURE","feedback":[]}
```

```json
{"recordId":123,"evaluationStatus":"READY","score":99,"aiStatus":"INVALID_RESPONSE","feedback":[]}
```

```json
{"recordId":123,"evaluationStatus":"READY","score":99,"aiStatus":"CONFIGURATION_ERROR","feedback":[]}
```

```json
{"recordId":123,"evaluationStatus":"READY","score":99,"aiStatus":"SYNTHETIC_SCOPE_DENIED","feedback":[]}
```

재조회 여부는 `evaluationStatus`를 기준으로 판단한다. `QUEUED` 또는 `RUNNING`이면 화면이 열려 있는 동안 재조회한다. `READY` 등 종료 상태에 도달하면 `aiStatus`에 맞는 결과를 표시하고 재조회를 멈춘다. `READY`에서는 `aiStatus`가 실패/범위 차단이어도 재조회를 멈춘다. 화면을 닫으면 재조회를 멈추며, 서버 평가 작업은 취소되지 않는다. 서버 점수와 AI 성공을 구분한다. 서버 조립 사실만으로 AI 성공을 선언하지 않고, READY feedback의 행동 조언은 실제 provider 응답을 검증해 남긴 문장이다. Android의 DTO/상태 분기에는 두 새 AI 상태를 반영해야 한다.
