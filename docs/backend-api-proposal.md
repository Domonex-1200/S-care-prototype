# Backend API 및 DTO 제안 — 초안

작성일: 2026-11-09. 기준 `origin/main = 98ef4adc384a5ad1f37b558f39337fc670e06132`.
**PROPOSED / 팀 합의 전 초안**. 이 문서의 새 URL·필드·상태 이름·HTTP 응답 후보는 FIXED가 아니며 구현되지 않았다. 기존 [API 계약](api-contract.md)을 대체하거나 승인 상태를 변경하지 않는다. R번호는 [루틴 제품 정책](routine-requirements.md), D번호는 [차이 분석](backend-gap-analysis.md)의 미결정 항목이다.

## 1. 기존 API와 호환성 경계

Auth/User/기록의 기존 구현을 유지한다. 기존 POST summary body, 선택 `X-Candidate-Id`, 201+Location+전체 응답, 숫자 Long recordId, page=0/size=20(1~100), startedAt DESC/id DESC를 바꾸지 않는 확장안을 우선 검토한다. 이 구현 보존은 세부 항목의 공동 승인 상태를 FIXED로 승격한다는 뜻이 아니다.

기존 기본 summary의 필수/선택 규칙:

| 필드 | 현재 의미·타입 | 확장 시 유지할 경계 |
|---|---|---|
| exerciseType | SQUAT/LUNGE/PUSH_UP/PLANK | enum rename·숫자 ordinal 수신 금지 |
| startedAt/endedAt | UTC ISO-8601 Instant | 날짜·루틴 권한·frame timestamp와 분리 |
| durationMs | 비음수 Long, 개별 Session 경과 | pause/세트 휴식 포함, 루틴 중단 제외 시간으로 재정의 금지 |
| repetitionCount/holdDurationMs | 반복은 rep 필수·hold null, 플랭크는 반대 | 미적용 null과 실적 0 구분, hold는 ms |
| score/feedbackCodes | nullable score, nullable/빈 배열 feedback | 임의 점수·정상 비율·registry 생성 금지 |
| X-Candidate-Id | owner 범위 안정 후보 키 | 같은 키·같은 DTO는 같은 기록, 다른 DTO 409. header 없는 기존 호출 허용, 안전한 재시도 보장은 없음 |

선택 `sessionDetails` 추가안과 별도 `/api/v2/exercise-records` 또는 상세 확장 endpoint 대안을 비교한다. 추천 후보는 기본 필드를 유지한 선택 확장이지만 승인 전에는 어느 안도 구현하지 않는다. 기존 DB payload에 새 필드가 없으면 미수집으로 읽고 빈 세트/0세트/정상 완료로 채우지 않는다. 기존 candidate에 뒤늦게 세트 정보를 붙여 재전송하면 현재 DTO 동등성 규칙과 충돌하므로 기존 후보는 동결하고 별도 보강 계약 또는 버전 분리가 필요하다.

기존 Android parser는 기본 필드를 명시적으로 읽는다. 추가 응답 필드가 허용되는지 기존 버전별 fixture로 검증하고, 새 필드를 필수화하거나 기존 타입·status를 바꾸지 않는다. 루틴 기록이 기존 목록에 나타나면 월간 횟수 중복 계산과 전체 페이지 수 변화도 함께 점검한다.

## 2. API 목록 후보

모두 `/api/v1` 아래의 **경로 후보**다. 새 ID의 타입은 `Id(TBD)`이며 예시 문자열이 UUID/문자열 타입 확정은 아니다. 기존 recordId만 Long 숫자로 유지한다. 보호 API는 principal 기준 owner 검사와 활성 사용자 검사를 적용하는 안이다. 실행 쓰기는 JWT 외에도 별도 실행 권한 확인이 필요하다.

| 범위·정책 | Method / 후보 경로 | 요청 DTO 후보 | 응답 DTO·성공 status 후보 | 선행 결정 |
|---|---|---|---|---|
| 기록 상세 확장 | POST/GET `/exercise-records[/{recordId}]` 확장 | 기존 Request + 선택 SessionDetails | 기존 Response + nullable details, 기존 201/200 보존 | D02~D05 |
| 날짜/종목 필터 | GET `/exercise-records?startDate=&endDate=&timezone=&exerciseType=&page=&size=` | RecordFilterQuery | 기존 Page, 200 | D01, 기간 제한/오류 |
| 달력 | GET `/exercise-records/calendar?month=&timezone=` | CalendarQuery | CalendarMonthResponse, 200 | D01/D02, 집계 포함 기준 |
| 월간 요약 | GET `/exercise-records/monthly-summary?month=&timezone=` | MonthlyQuery | MonthlySummaryResponse, 200 | D01/D02, 중복/부분 집계 |
| 기본 루틴 R02/R08 | GET `/routine-templates`, GET `/routine-templates/{templateId}` | 목록 Query(TBD), 없음 | TemplatePage/TemplateResponse, 200 | 콘텐츠·버전·제공 방법 |
| 복사 R08/R09 | POST `/routine-templates/{templateId}/copies` | RoutineCopyRequest | RoutineResponse, 201+Location 후보 | 복사 이름·기준 버전 |
| 개인 CRUD R01/R06/R09 | POST/GET `/routines`, GET/PUT/DELETE `/routines/{routineId}` | RoutineWriteRequest / Query / revision 삭제 조건 | RoutineResponse/Page 201/200, 삭제 204 후보 | 편집 충돌·삭제 제한 R18 |
| 시작 R01/R14/R16/R24 | POST `/routine-executions` | ExecutionStartRequest | ExecutionResponse, 201 후보 | snapshot·단독항목 실행 의미 |
| 현재/이력 R05/R33 | GET `/routine-executions/current`, GET `/routine-executions`, GET `/routine-executions/{executionId}` | 이력 page/filter(TBD) | CurrentExecutionResponse(없음 표현 TBD), Page/ExecutionResponse 200 | 활성 슬롯·페이지·정보 노출 |
| 항목 시작/세트/항목 종결 R03/R10/R19/R35 | POST `/routine-executions/{executionId}/commands` | ExecutionCommandRequest (종류별 tagged payload 후보) | CommandReceipt + ExecutionResponse 참조, 200 후보 | 명령 순서·멱등·세트 원자성 |
| 중단/재개/전체 종결 R04/R11/R25/R30~32 | 위 commands의 별도 command 종류 / 명시적 action URL 대안 | Suspend/Resume/Finish/Terminate payload | 확정 상태+receipt, 200 후보 | 시간·부분 캡처·플랭크 |
| 명령 결과 확인 R20/R21 | GET `/routine-executions/{executionId}/commands/{commandId}` | 없음 | CommandReceipt, 200/미발견 표현 TBD | 부재=최종 실패 아님 |
| 정상 권한 이전 R13/R22 | POST `/routine-executions/{executionId}/handoffs` 및 `/{handoffId}/accept` | HandoffPrepare/AcceptRequest | HandoffResponse/ExecutionResponse, 201/200 후보 | drain 증명·기존 기기 동결 |
| 강제 복구 R23/R26 | POST `/routine-executions/{executionId}/recoveries` | RecoveryRequest | 새 실행 권한+마지막 확정 상태, 200 후보 | 명시 확인·오래된 요청 정책 |
| 개별 저장 상태·종결 D04 | GET `/exercise-record-save-candidates/{candidateId}`, POST `/{candidateId}/close` | CloseCandidateRequest | SaveCandidateState/ClosureResponse | 기존 POST와 원자 연결, opt-in/version 전략 |

commands 단일 endpoint는 버전·멱등 처리 일관성을 위한 후보다. 명시적 `/pause`, `/resume`, `/items/{id}/complete` 등의 action endpoint를 선호할 수도 있다. 종류별 DTO validation과 OpenAPI 표현 복잡도를 비교해 공동 결정한다. 오류 코드 이름도 아직 정하지 않는다.

## 3. 요청·응답 DTO 후보와 JSON

아래 JSON은 합성 예시다. `TBD_...` 문자열은 미확정 enum/ID 위치를 나타내는 설명용 값이며 실제 서버가 받는 wire code가 아니다. 모든 신규 필드명·필수성·길이·범위·상한은 공동 검토 대상이다. 기존 단위·운동별 null 규칙만 재사용한다.

### 3.1 기록 상세 및 날짜

SessionDetails 후보: `schemaVersion`, `goal`, `sets[]`, `endReason`; 목표는 반복/플랭크 배타 구조, 세트는 완료 여부와 진행 중 실적을 구분한다. currentSetNumber만으로 완료 세트 수를 유추하지 않는다. details=null은 과거 미수집, sets=[]는 수집했으나 세트 없음이라는 후보 의미다. 미시작·skip에는 개별 record 자체를 만들지 않으며 실적 0인 시작 운동의 보존 기준은 합의가 필요하다.

```json
{
  "exerciseType": "SQUAT",
  "startedAt": "2026-11-09T09:00:00Z",
  "endedAt": "2026-11-09T09:04:00Z",
  "durationMs": 240000,
  "repetitionCount": 15,
  "holdDurationMs": null,
  "score": null,
  "feedbackCodes": [],
  "sessionDetails": {
    "schemaVersion": 1,
    "goal": {"setCount": 3, "repetitionsPerSet": 10, "holdDurationMsPerSet": null},
    "sets": [
      {"setNumber": 1, "repetitionCount": 10, "holdDurationMs": null, "status": "TBD_COMPLETED"},
      {"setNumber": 2, "repetitionCount": 5, "holdDurationMs": null, "status": "TBD_PARTIAL"}
    ],
    "endReason": "TBD_PARTIAL_EXIT"
  }
}
```

응답 후보는 기존 기본 필드에 `recordId: 101`, `createdAt`, nullable `sessionDetails`와 nullable `routineExecutionRef`(execution/item/attempt 식별자)를 포함한다. 기존 recordId 타입은 변경하지 않는다.

PLANK 상세 goal 후보는 `{"setCount":3,"repetitionsPerSet":null,"holdDurationMsPerSet":30000}`, 실적은 `repetitionCount:null, holdDurationMs:45000`처럼 ms를 사용한다. 루틴 부분 실적의 예시이며 현재 PlankSessionOutcome이 이 부분값을 생성한다는 뜻이 아니다. 플랭크 중단 데이터 제공 방법은 D05를 먼저 합의한다.

필터 예: `startDate=2026-11-01&endDate=2026-11-30&timezone=Asia%2FSeoul`. 날짜의 포함/제외 표기는 미정이며, 후보는 startDate 이상·endDate 포함을 내부 `[첫날 시작 Instant, 마지막날 다음날 시작 Instant)`로 변환한다. 다른 후보는 endDate 자체를 배타로 정의하는 방식이다. DST 때문에 24시간을 단순 곱하지 않고 각 지역 날짜의 시작을 계산하는 검증이 필요하다. timezone 생략 기본값·잘못된 zone·과도한 기간·start>end 거절 정책은 합의 대상이다.

CalendarMonthResponse / MonthlySummaryResponse 예시:

```json
{
  "month": "2026-11", "timezone": "Asia/Seoul",
  "days": [{"date": "2026-11-09", "recordCount": 2}],
  "summary": {
    "recordCount": 2, "exerciseTypeCount": 2, "activeDayCount": 1,
    "completedSetCount": null, "recordsWithoutSetDetails": 2
  }
}
```

달력과 월간 요약을 합칠지 별도 제공할지 TBD다. `completedSetCount=null` 예시는 세트 자료가 없어 0으로 단정하지 않음을 보여준다. 알려진 세트만 합산+coverage 응답 대안도 있다. 운동 횟수=record 수/목표 완료 수/루틴 수 중 무엇인지, 부분 수행 포함 여부, 종목 필터와 일수의 적용 범위, 루틴 실행과 하위 record 중복 집계 방지를 먼저 결정한다.

### 3.2 루틴 CRUD 및 복사

RoutineWriteRequest 후보: name, expectedRevision(수정 시), items[]; 항목마다 고유 identity·순서·운동·목표·운동 사이 휴식 설정. 세트별 서로 다른 목표 허용 여부는 TBD이므로 아래는 기존 단일 목표 반복형의 예다. 클라이언트 임시 항목키와 서버 영속 ID의 관계도 미정이다.

```json
{
  "name": "하체 루틴", "expectedRevision": 3,
  "items": [
    {"itemId": "TBD_ITEM_A", "position": 1, "exerciseType": "SQUAT",
     "goal": {"setCount": 3, "repetitionsPerSet": 10, "holdDurationMsPerSet": null},
     "restAfterMs": 60000},
    {"itemId": "TBD_ITEM_B", "position": 2, "exerciseType": "SQUAT",
     "goal": {"setCount": 2, "repetitionsPerSet": 8, "holdDurationMsPerSet": null},
     "restAfterMs": 60000}
  ]
}
```

RoutineResponse는 routineId/revision/name/sourceTemplateRef/items/createdAt/updatedAt 후보다. create에서는 expectedRevision 생략, 복사 요청은 `{"name":"복사한 루틴","sourceRevision":1}` 후보. TemplateResponse는 소유 개인 정보 없이 templateId/revision/name/items를 제공하는 안이다. 목록은 content/page/size/totalElements/totalPages 재사용 후보이며 새 목록의 기본값·크기는 TBD다. 삭제는 body 없음+revision precondition 후보로 R18 검사와 동시 시작을 직렬화한다. 루틴 편집/삭제가 과거 snapshot을 바꾸지 않아야 한다.

### 3.3 실행 생성·상태·명령

ExecutionStartRequest 예: 전체 실행과 항목 단독 실행의 `scope`를 구분하는 후보다. 단독 실행이 루틴 실행 활성 슬롯을 점유할지, 기존 단일 운동 시작으로 연결하고 출처만 남길지는 R01/D05 공동 결정이다. 아래는 전자를 설명하는 예이며 확정안이 아니다.

```json
{
  "routineId": "TBD_ROUTINE", "routineRevision": 4,
  "scope": "TBD_WHOLE_ROUTINE", "selectedItemId": null,
  "startKey": "example-start-001", "deviceInstallationId": "example-device-a"
}
```

ExecutionResponse 예:

```json
{
  "executionId": "TBD_EXECUTION", "revision": 8,
  "status": "TBD_RUNNING", "snapshotVersion": 1,
  "sourceRoutineId": "TBD_ROUTINE", "sourceRoutineRevision": 4,
  "snapshot": {"name": "하체 루틴", "items": [
    {"executionItemId": "TBD_EXEC_ITEM_A", "position": 1, "exerciseType": "SQUAT",
     "goal": {"setCount": 3, "repetitionsPerSet": 10, "holdDurationMsPerSet": null},
     "restAfterMs": 60000}
  ]},
  "currentItemId": "TBD_EXEC_ITEM_A",
  "items": [{"executionItemId": "TBD_EXEC_ITEM_A", "status": "TBD_IN_PROGRESS",
             "attemptId": "TBD_ATTEMPT", "confirmedSets": [], "recordIds": []}],
  "startedAt": "2026-11-09T09:00:00Z", "suspendedAt": null, "endedAt": null,
  "activeDurationMs": 120000, "progress": {"processedItems": 0, "achievedItems": 0, "totalItems": 1},
  "lastAcceptedCommandId": "example-command-007"
}
```

권한 보유자에게만 별도 `ExecutionAuthority`(deviceInstallationId/authorityEpoch/credential 후보)를 응답하는 안이다. device ID는 주장값이며 인증 수단이 아니다. 조회 DTO에 비밀 credential을 노출하거나 JWT를 실행 권한 자체로 쓰지 않는다. 비보유 기기의 조회 범위·오래된 결과 조회 여부는 TBD다. CurrentExecutionResponse의 없음은 null wrapper/204 등 선택이 필요하다.

ExecutionCommandRequest 예: 세트 번호는 항목·시도 범위이며 같은 운동 종목명으로 합치지 않는다.

```json
{
  "commandId": "example-command-008", "expectedRevision": 8, "authorityEpoch": 2,
  "type": "TBD_SET_COMPLETED", "executionItemId": "TBD_EXEC_ITEM_A", "attemptId": "TBD_ATTEMPT",
  "payload": {"setNumber": 1, "repetitionCount": 10, "holdDurationMs": null,
              "occurredAt": "2026-11-09T09:02:30Z"}
}
```

CommandReceipt 후보: `commandId`, `outcome`, `acceptedRevision`, `confirmedAt`, `executionId`, `recordIds`, `execution` 또는 상태 조회 링크. 예: `{"commandId":"example-command-008","outcome":"TBD_APPLIED","acceptedRevision":9,"recordIds":[]}`. 세트만으로 최종 개별 record를 만들지/임시 부모를 만들지는 DB/집계와 합의해야 한다. 성공 재시도는 같은 확정 효과·receipt를 반환하는 후보지만 현재 revision과 최초 receipt revision을 구분해야 한다.

| 명령 payload 후보 | 필드 후보 | 확정할 동작 |
|---|---|---|
| 항목 시작 | executionItemId, attemptId/clientAttemptKey | 직전 처리·사용자 확인, 재시작 시 이전 실적 관계 |
| 세트 완료 | item/attempt/set 식별, 실제 rep 또는 accepted hold, occurredAt | 완료 한번, 목표 초과 이월 없음, 총합/중복 검증 |
| 항목 완료/부분 종료 | item/attempt, frozen summary, sessionDetails, recordCandidateKey | record 생성+항목 상태+receipt 원자성. 세트 checkpoint와 최종 summary를 이중 합산하지 않음 |
| skip | item ID, 필요 시 reason 후보 | 미시작만 허용, 개별 record 없음 |
| 루틴 중단 | client suspension time, 마지막 로컬 command sequence, 활성 구간 측정값 | offline/강제 종료 처리, 세트 중간 자동 복원 금지 |
| 재개 | expectedRevision, 명시 사용자 확인 | 서버 권한 확인 후 마지막 부분 실적 안내·새 attempt로 시작 |
| 전체 완료 | 마지막 확정 revision | 모든 항목 처리 후 전체/부분 완료 서버 판정 |
| 중도 종료 | 현재 부분 summary, reason, 마지막 로컬 command sequence | 기존 확정 실적 유지·진행 실적 저장·미시작 record 미생성 |

### 3.4 기기 전환·강제 복구·저장 취소

정상 handoff 준비 예: `{"commandId":"handoff-1","expectedRevision":12,"authorityEpoch":2,"finalLocalSequence":25}`. 기존 기기에서 신규 운동 변경 생성을 동결하고, 내구 큐의 sequence 25까지 서버 확정을 확인한 뒤 서버가 일회성 handoff proof를 발행하는 후보다. accept 요청은 proof+대상 device+사용자 확인을 포함하는 안이며 proof의 형태·만료·재전송 정책은 TBD다. 서버는 미접속 기기의 큐를 직접 관측할 수 없으므로 정상 전환 증명 없이 준비 완료로 응답하지 않는다.

강제 복구 예: `{"recoveryKey":"example-recovery-1","expectedRevision":12,"confirmedByUser":true,"targetDeviceInstallationId":"example-device-b"}`. 사용자에게 서버 마지막 확정 시각/진행만 보여주고 새 세대를 발행한다. 응답 후보는 ExecutionResponse+새 Authority+유실 가능 구간 안내 데이터다. 미동기화 실적의 존재·개수를 서버가 확정해 보여주지 않는다. 이전 기기에서 새 기기로 충돌 기록을 병합하는 정책은 이번 요구에서 자동 허용하지 않는다.

개별 저장 취소 D04는 별도 opt-in 프로토콜 후보다. 조회 예: `{"candidateId":"example-candidate","state":"TBD_CLOSED_UNSAVED","recordId":null}`. close 요청 후보는 requestId와 expectedState/version. record가 이미 있으면 저장된 결과를 반환하고, 없으면 tombstone을 같은 직렬화 경계로 확정해야 한다. 이후 늦은 POST는 기록을 생성할 수 없어야 한다. **현재 POST는 tombstone을 보지 않으므로 상태 조회/close endpoint만 추가해서 보장을 주장할 수 없다.** 기존 클라이언트 opt-in·종결 후 새 requestId 재시도와 새 candidate 발급 기준·보관 기간을 먼저 협의한다. 단순 requestId 종결은 같은 candidate의 다른 attempt까지 막는 보장이 아니다.

## 4. 실행·항목 상태 전이 후보

Enum wire 이름은 TBD이며 아래 한국어 상태는 R 문서의 개념이다.

| 대상 | 전이 후보 | 가드·효과 |
|---|---|---|
| 실행 | 없음 → 진행 중 | online 승인, 계정 활성/재개 슬롯 비어 있음, snapshot 확정 |
| 실행 | 진행 중 → 일시 중단·재개 가능 | checkpoint/중단 경계 보관, 활성 슬롯 유지 |
| 실행 | 일시 중단 → 진행 중 | 인증+실행 권한 확인, 기존 부분 실적 안내, 세트 중간 자동 재개 없음 |
| 실행 | 진행 중 → 전체 완료 | 모든 항목 처리 + 모두 목표 달성 |
| 실행 | 진행 중 → 부분 완료 | 모든 항목 처리 + skip/부분 수행 존재 |
| 실행 | 진행 중 또는 중단 → 중도 종료 | 이미 확정 실적 유지·진행 실적 저장, 활성 슬롯 해제 |
| 항목 | 대기 → 진행 중 | 수동 시작, 현재 순서·권한 검사 |
| 항목 | 대기 → 건너뜀 | 개별 record 생성하지 않음, 진행률만 반영 |
| 항목 | 진행 중 → 완료 | 목표 달성 실적 검증·record 연결 |
| 항목 | 진행 중 → 부분 수행 | 실적 보존 후 수동 다음 항목, 진행률만 반영 |
| 항목 | 진행 중 → 중단된 시도 보존 → 재시작 | 항목 lifecycle와 attempt 분리 후보. 이전 부분 실적 및 새 시도의 합산/달성 기준 공동 결정 |

terminal 상태는 임의 재개/수정하지 않는 후보며, 허용된 동일 명령 재응답과 신규 쓰기는 구분한다. 중도 종료 실행의 미시작 항목은 개별 기록을 만들지 않는다. 이를 대기 유지/실행 종료로 미수행 표시 중 어느 것으로 응답할지 TBD이며 자동 skip 처리해 진행률을 올리지 않는다.

R34/35에 따라 진행률 분자는 완료+건너뜀+부분 수행 항목 수, 달성률 분자는 실제 목표 달성 항목 수다. 분모는 snapshot 항목 수이고 중복 종목도 각각 센다. 빈 루틴 허용·반올림·중도 종료 최종 표시는 TBD. 세트 완료 개수/총 rep만으로 목표 달성을 추측하지 않는다.

## 5. 중복·역순·동시 요청 처리 후보

| 위험 | 후보 처리·검토할 대안 |
|---|---|
| 시작 응답 유실 | owner+startKey로 동일 snapshot 실행 한 번 생성. 같은 key 다른 입력은 충돌 후보. R14 활성 슬롯 확보와 같은 트랜잭션 |
| 명령 중복 | execution+commandId 유일성 및 불변 payload/의미 동등성 저장. receipt+효과 원자 commit. 키만 같고 내용 다르면 명시 충돌 |
| 세트 중복 | executionItem+attempt+set identity로 완료 한번. 새 commandId로 재전송해도 같은 세트를 두 번 가산하지 않음 |
| 역순/누락 | expectedRevision + 로컬 sequence 가드로 거절·재조회 후보 / 제한적 buffer 대안. 시간 timestamp로 last-write-wins 처리 금지. offline 큐는 의존 순서대로 재생 |
| 세트 저장 대 항목 종료 | 실행 또는 항목 lock + revision. 뒤늦은 세트가 종결 뒤 실적을 덮어쓰지 못하도록 설계. 최종 summary와 checkpoint 일치/보강 규칙 합의 |
| 동시 시작/루틴 삭제 | 사용자 활성 슬롯·루틴 잠금 순서와 FK/unique 보강. 삭제 체크 후 별도 트랜잭션 시작을 허용하는 경합 방지 |
| 강제 복구 대 이전 기기 저장 | authority epoch 검증과 상태·record·receipt 변경을 원자 처리. 복구가 먼저 commit되면 이전 세대 신규 저장 차단. 먼저 commit된 저장은 확정 상태에 포함 |
| 이전 세대 command 재시도 | 과거 receipt 조회만 허용 / 모두 stale 응답 중 선택. 어떤 안이든 현재 진행 변경 금지, 클라이언트 충돌 기록 자동 삭제 금지 |
| 기존 기록 API로 우회 | 루틴 종결을 기존 무권한 summary POST로 fallback하지 않음. 루틴 출처/권한을 검증하는 저장 경계 필요. 서버는 출처 없는 임의 summary가 실제 옛 루틴 실적인지 추정할 수 없음을 명시 |
| 일시적 DB 충돌 | rollback 확인 후 같은 키로 제한 재시도 후보. deadlock/timeout을 최종 미저장으로 단정하지 않음 |

구현 후보는 현재 소규모 구조에 맞춘 JPA 트랜잭션+유일 제약+revision/행 잠금이다. Redis/분산 큐/Event Sourcing 도입을 전제하지 않는다. DB별 잠금 효과와 격리 수준은 [차이 분석 §6](backend-gap-analysis.md)의 실DB 검증 대상이다.

## 6. 오류·시간·검토 게이트

기존 ErrorResponse(code/message/timestamp)를 유지하는 안이다. 기존 `EXERCISE_RECORD_IDEMPOTENCY_CONFLICT`와 `EXERCISE_RECORD_NOT_FOUND`는 관측된 코드 그대로 유지한다. 새 오류는 아래 **상황 분류만 제안**하며 이름·상세 status·재시도 가능 여부는 미확정이다.

| 상황 | HTTP 후보 | 클라이언트 처리 검토 |
|---|---|---|
| 필수/단위/상태 입력 오류 | 400 | 새 키로 자동 우회하지 않음 |
| 인증 만료/신원 없음 | 기존 401 | 계정 복원 정책에 따라 재인증, 다른 계정으로 큐 전송 금지 |
| 타인 리소스/권한 없음 | 403 또는 은닉 404 | 기존 record의 타인 404 유지, 신규 리소스 공동 결정 |
| 활성 실행 존재·편집/명령 revision 충돌·삭제 제한 | 409 후보 | 현재 상태 조회·사용자 선택 |
| 이전 실행 권한 | 409/403 후보 | 현재 상태 변경 없음, 로컬 충돌 보관·사용자 안내 |
| 저장 결과 불명확 | network/5xx/파싱 실패 | 성공/최종 미저장으로 바꾸지 않고 같은 키 결과 확인 |

루틴 시간 후보는 활성 구간 누적과 중단 interval 보관이다. 정상 휴식/단일 운동 pause는 루틴 중단과 분리한다. offline 앱 종료 시 마지막 살아 있던 시각은 서버가 즉시 알 수 없으므로 durable monotonic 구간·UTC 앵커·재접속 보고·확정 checkpoint 기준 중 신뢰 정책을 합의해야 한다. 휴식 타이머나 자정/서버 수신 시각만으로 실행 시간을 계산하지 않는다.

합의 게이트: Android(Outcome/부분 Plank/세트·큐·계정 복원/시간), Backend(멱등·소유권·순서·기기 권한/오류), DB(ERD/ID/JSON·정규화/unique·잠금/migration·보존). 승인 결과만 별도 공통 계약 PR에서 공식 문서에 반영하고, 이번 초안을 곧바로 API 구현 기준으로 사용하지 않는다.
