# 운동 기록 상세 저장·조회 — 계약 검토안과 구현 안내

상태: **PROPOSED / 검토 구현**. 이 문서는 팀 공통 API 계약의 FIXED 승인을 뜻하지 않는다. 사용자가 이번 대화에서 제공한 Master Prompt의 P0-1 중 운동 상세 범위를 구현한다. 날짜/달력/월간 집계, 최종 미저장 종결, 루틴·기기 전환은 별도 작업이다. 원본 정책 1~35와 P0/P1/P2를 변경하지 않는다. 기존 `docs/backend-implementation-plan.md`가 기록·루틴을 P1, 기기 전환을 P2로 분류한 부분보다 원본 Master의 P0/P1을 우선한다.

## 기준과 기존 Android 모델 비교

작업 브랜치 `feat/jaehui-workout-record-details`는 시작 시 깨끗했으며 HEAD는 이전 DB 프로필 커밋 `5ffc92c`였다. 원격 main을 fetch하고 동일 파일 트리인 DB 프로필 병합 커밋 `3688b82`로 fast-forward했다. 다른 작업의 reset/restore/stash나 변경 덮어쓰기는 없었다.

| 소스 | 현재 실제 데이터 | 서버 확장으로 넘길 때 주의점 |
| --- | --- | --- |
| `RepetitionWorkoutGoal` | 운동 종류, repetitionsPerSet, setCount | 현재 단일 목표를 세트마다 반복. 세트별 다른 목표를 지원한다고 가정하지 않음 |
| `WorkoutSaveCandidate` | 동결된 목표, 완료 세트 목록, 현재 세트 횟수, 시각/경과, candidateId | 부분 저장 후보. 기존 네트워크 Mapper는 기본 summary로 축소함 |
| `WorkoutSessionOutcome` | 위 실적과 GOAL_COMPLETED/PARTIAL_RECORD_SAVED/RECORD_DISCARDED | 폐기 Outcome은 toSummary()가 null. 정상 완료는 서버 저장 성공을 뜻하지 않음 |
| `WorkoutSessionController` | 세트 완료 시 현재 횟수를 완료 목록으로 이동한 뒤 0으로 만듦 | RESTING 중 currentSetNumber가 방금 완료한 번호일 수 있음. 번호만 보고 현재 0세트를 중복 추가하면 안 됨 |
| `PlankSessionOutcome` | 목표 완료한 모든 세트 유지시간, acceptedHoldDurationMs 합계 | 현재 정상 완료만 생성. 부분 Plank 데이터가 이 Outcome으로 전송된다고 보고하지 않음 |
| `ExerciseRecordMapper` / `RecordDtos.kt` | 기본 8개 요청 필드, 결과 전체의 합계만 전송 | sessionDetails 필드가 없음. 앱은 아직 새 상세를 보내거나 표시하지 않음 |
| `ExerciseRecordApi` | 기본 응답 필드를 이름별로 읽고 추가 필드는 읽지 않음 | 새 응답 필드가 기존 필드를 바꾸지 않음. 실제 Android 빌드/기기 연동은 별도 검증 |

## 계약 선택지·권장안·승인 경계

권장안은 기존 `/api/v1/exercise-records` 요청/응답에 선택적 `sessionDetails`만 추가하는 것이다. 대안은 별도 버전 endpoint이나 동일 저장·권한·멱등 처리가 이중화되고 Android 전환 범위가 커진다. 이번 브랜치는 권장안의 검토 가능한 구현·테스트를 제공한다. shared `docs/api-contract.md`나 과거 조사 문서를 FIXED로 바꾸지 않는다.

Android/Backend/DB 공동 검토 사항:

- 필드명·schemaVersion=1 및 아래 세트/종료 사유 검증 규칙의 공통 계약 채택 여부.
- 현재 Android와 같은 균일한 세트 목표를 우선 사용. 세트별 다른 목표가 필요하면 별도 schema 개정이 필요하다.
- 세트 실적은 원값을 보존한다. COMPLETED는 목표 이상, PARTIAL은 목표 미만이며 서버가 초과 실적을 목표로 cap하지 않는다. 현재 Android는 자체적으로 cap하므로 일반적으로 목표와 같다.
- 시작한 운동의 0실적 부분 저장을 허용하는 안이다. 서버는 summary만으로 실제 시작 여부를 증명하지 않는다. 루틴에서 미시작/skip 항목에 기록을 만들지 않는 검증은 향후 루틴 상태 전이 계층 책임이다.
- `PARTIAL_RECORD_SAVED`는 요청한 부분 결과 보존 사유이다. 클라이언트의 저장 성공 판정은 서버 응답을 확인해야 하며, 요청 코드 자체로 성공을 선언하지 않는다.

위 의미가 바뀌면 DTO/검증 fixture 및 Android Mapper 인계를 함께 수정해야 한다. 이는 제품 정책 1~35를 새 미결정으로 바꾸는 질문이 아니라 상세 wire 계약의 검토다.

## API 및 DTO

기존 endpoint·JWT owner·HTTP status·오류 형식·UTC ISO-8601·ms를 유지한다.

| Method / 경로 | 동작 |
| --- | --- |
| POST `/api/v1/exercise-records` | 기존 8필드 + 선택 sessionDetails, 201/Location/전체 결과 |
| GET `/api/v1/exercise-records/{recordId}` | 소유자 기록 상세, 200 |
| GET `/api/v1/exercise-records?page=0&size=20` | 기존 정렬/페이지 그대로, content의 각 기록에 수집된 상세 포함 |

### SessionDetails v1

| 필드 | 타입 / 의미 |
| --- | --- |
| `sessionDetails` | 생략/null: 상세 전체 미수집. 구버전 요청과 동등하며 응답에서도 이 필드를 생략하여 기존 형태 유지 |
| `schemaVersion` | 상세 객체가 있으면 정수 1 필수. 없는 값이나 알 수 없는 버전은 400 |
| `goal` | null/생략: 목표 미수집. 객체가 있으면 양수 setCount 및 운동에 맞는 양수 목표 필수 |
| `goal.repetitionsPerSet` | 반복 운동 양수 Integer, PLANK는 null |
| `goal.holdDurationMsPerSet` | PLANK 양수 Long ms, 반복 운동은 null |
| `sets` | null/생략: 세트 자료 미수집, 합계에서 세트를 추정하지 않음. []: 수집된 세트 실적 없음, 기본 합계는 실제 0이어야 함 |
| `sets[].setNumber` | 1부터 연속 정수, 중복/역순/누락 금지. 배열은 전체 수집된 실적을 표현하며 임의 일부 행만 보내지 않음 |
| `sets[].status` | COMPLETED 또는 PARTIAL. PARTIAL은 마지막 하나만 허용. 대기/진행 중 루틴 상태를 이 최종 결과 enum과 혼합하지 않음 |
| `sets[].repetitionCount` | 반복 운동 비음수 Integer, PLANK는 null. 해당 값 누락은 400이며 0으로 보정하지 않음 |
| `sets[].holdDurationMs` | PLANK 비음수 Long ms, 반복 운동은 null. 해당 값 누락은 400이며 0으로 보정하지 않음 |
| `endReason` | null/생략: 사유 미수집. GOAL_COMPLETED 또는 PARTIAL_RECORD_SAVED. RECORD_DISCARDED는 인식하지만 저장 요청에서는 400으로 거부 |

적용되지 않는 수치 필드의 null과 상세 자료 전체의 미수집 null은 해당 필드의 운동 종류/위치로 구분한다. 실제 실적 0은 숫자 0으로만 표현한다. 빈 배열과 null을 동등하게 정규화하지 않는다. 목표/사유만 수집한 경우 sets=null도 허용한다.

검증:

- 수집된 sets의 실적 합계는 기본 summary의 repetitionCount 또는 holdDurationMs와 정확히 같아야 한다. 경과 durationMs와 유지시간·세트 합계를 혼동하지 않는다.
- goal이 있으면 세트 수는 목표 이하, COMPLETED 실적은 세트 목표 이상, PARTIAL 실적은 목표 미만이다. 전체 목표의 Integer/Long 범위 및 Long 세트 합계 overflow를 거부한다.
- GOAL_COMPLETED는 goal과 sets가 모두 있어야 하며 목표 세트 전체가 COMPLETED여야 한다. 모두 달성한 경우 PARTIAL_RECORD_SAVED는 거부한다. endReason=null인 기록의 사유를 서버가 채우지 않는다.
- 미시작 다음 세트용 가짜 0행을 추가하지 않는다. 이미 시작한 현재 세트에서 실제 0을 수집했을 때는 PARTIAL/0으로 표현할 수 있다. 휴식 중 종료라면 완료 목록만 보낼 수 있다.
- 잘못된 schema·enum(숫자 ordinal 포함)·실적·합계는 기존 400 VALIDATION_ERROR/code/message/timestamp로 응답한다. 같은 후보의 유효하지만 다른 내용은 기존 409 EXERCISE_RECORD_IDEMPOTENCY_CONFLICT다.
- score/feedbackCodes 정책, durationMs 계산 및 UTC 시각 검증은 기존대로이며 새 분석값을 만들지 않는다.

### 반복 운동 부분 저장 예시

```http
POST /api/v1/exercise-records
Authorization: Bearer <access-token>
X-Candidate-Id: example-details-001
Content-Type: application/json

{
  "exerciseType":"SQUAT",
  "startedAt":"2026-11-09T09:00:00Z",
  "endedAt":"2026-11-09T09:02:00Z",
  "durationMs":120000,
  "repetitionCount":7,
  "holdDurationMs":null,
  "score":null,
  "feedbackCodes":[],
  "sessionDetails":{
    "schemaVersion":1,
    "goal":{"setCount":3,"repetitionsPerSet":5,"holdDurationMsPerSet":null},
    "sets":[
      {"setNumber":1,"status":"COMPLETED","repetitionCount":5,"holdDurationMs":null},
      {"setNumber":2,"status":"PARTIAL","repetitionCount":2,"holdDurationMs":null}
    ],
    "endReason":"PARTIAL_RECORD_SAVED"
  }
}
```

201 응답 예시이다. GET 상세 및 목록에서도 같은 sessionDetails를 반환한다. 값은 합성 예시이며 실제 연결 결과가 아니다.

```json
{
  "recordId":101,
  "exerciseType":"SQUAT",
  "startedAt":"2026-11-09T09:00:00Z",
  "endedAt":"2026-11-09T09:02:00Z",
  "durationMs":120000,
  "repetitionCount":7,
  "holdDurationMs":null,
  "score":null,
  "feedbackCodes":[],
  "createdAt":"2026-11-09T09:02:01Z",
  "sessionDetails":{
    "schemaVersion":1,
    "goal":{"setCount":3,"repetitionsPerSet":5,"holdDurationMsPerSet":null},
    "sets":[
      {"setNumber":1,"status":"COMPLETED","repetitionCount":5,"holdDurationMs":null},
      {"setNumber":2,"status":"PARTIAL","repetitionCount":2,"holdDurationMs":null}
    ],
    "endReason":"PARTIAL_RECORD_SAVED"
  }
}
```

PLANK 예시는 `repetitionCount:null`, `holdDurationMs:30500`, goal은 `setCount:2/repetitionsPerSet:null/holdDurationMsPerSet:30000`, 세트는 COMPLETED/30000ms와 PARTIAL/500ms이다. 서버는 이 요청을 저장할 수 있지만 현재 Android PlankOutcome의 부분 수행 연동 완료를 뜻하지 않는다.

### 후보 업그레이드와 과거 JSON 호환성

| 저장된 후보 | 재전송 | 결과 |
| --- | --- | --- |
| 구버전 기본 payload | 같은 기본 DTO, 상세 생략 또는 명시 null | 같은 recordId/createdAt, 201 |
| 구버전 기본 payload | 상세 추가 | 409, 원본 유지 |
| 상세 포함 payload | 동일 상세·기본 DTO(객체 필드 순서/생략 null 차이는 DTO 동등성 기준) | 같은 결과, 201 |
| 상세 포함 payload | 상세 제거, 목표·세트·사유 변경 | 409, 원본 유지 |
| 아직 서버에 저장 안 된 구버전 후보 | 이전에 동결한 기본 payload 그대로 | 새 기본 기록 저장 가능 |

앱 업데이트 때 대기 중인 기존 후보를 상세 DTO로 재작성하지 않는다. 응답 유실 뒤 같은 후보로 다시 보낼 때도 동결된 snapshot을 유지해야 한다. 409를 피하려고 자동으로 새 candidate를 발급하면 별도 기록이 생길 수 있으므로 그렇게 처리하지 않는다. 상세 보강 API는 이번에 추가하지 않았다. explicit-null/omission 외에 feedbackCodes=null/[] 등 기존 의미를 임의로 동등하게 바꾸지 않는다.

과거 JSON은 그대로 읽고 sessionDetails=null로 취급하며 실제 저장 payload를 backfill하거나 목표·세트·사유를 추정하지 않는다. 응답에 없는 값은 UI에서 미수집으로 다뤄야 한다.

## 구현·루틴 재사용·DB 경계

- `ExerciseSessionDetails`는 불변 record와 방어적으로 복사한 세트 목록이다. Entity와 분리되어 향후 루틴 항목 요약 DTO에서 재사용할 수 있다.
- `SessionDetailsValidator`는 카메라/Android/DB에 의존하지 않는 순수 검증 함수다. HTTP @AssertTrue 검증과 서비스의 비 HTTP 호출 경계에서 같은 검증을 사용한다.
- `ExerciseRecordService.create`의 기존 owner 쓰기 잠금·unique 제약·transaction·DTO 동등성 비교를 유지한다. 루틴에서 향후 이 서비스를 같은 트랜잭션으로 호출하면 상세 생성도 함께 rollback된다. 루틴 체크포인트·실행 권한·명령 멱등성 자체는 이 구현에 포함되지 않는다.
- 기존 `@Lob String payload` 안에 선택 구조를 저장하므로 Entity/테이블/컬럼/의존성 변경과 migration은 없다. 상세 필드별 SQL 집계나 정규화된 세트 테이블이 이미 구현된 것은 아니다.
- H2 테스트만 실제 실행하며 MySQL/PostgreSQL의 LOB·제약·잠금·동시성·재시작 보존은 미검증이다. 두 DB 최종 선정·Migration 도구는 팀 결정 후 별도 진행한다.

## Android 인계

현재 앱 코드와 공유 분석 모델을 변경하지 않았다. Android 담당자는 계약 공동 검토 후 다음을 구현해야 한다.

1. wire DTO에 선택 상세 필드와 조회 모델을 추가한다. 기존 후보 큐 snapshot은 그대로 보존한다.
2. 반복 운동 Candidate/Outcome의 목표·완료 목록을 개별 COMPLETED 행으로 변환하고, 시작한 현재 세트의 부분값만 PARTIAL 행으로 넣는다. RESTING의 번호·0값을 새 세트로 오인하지 않는다.
3. 폐기 Outcome은 전송하지 않는다. 부분 저장에서는 동결 시점의 상세와 합계가 함께 고정되어야 한다.
4. Plank 정상 완료는 goal 및 completedSetHoldDurations를 매핑한다. 부분 Plank는 저장 가능한 불변 부분 결과를 별도로 캡처하는 설계가 필요하다.
5. 상세가 없는 기존 기록의 UI에서 미수집을 유지한다. 앱 저장 큐·화면·실제 기기 E2E는 Android 담당 범위이며 이번 서버 테스트로 완료를 주장하지 않는다.

검증 결과·변경 파일·남은 요구사항·PR 초안은 [검증 보고서](workout-record-details-verification.md)를 따른다.
