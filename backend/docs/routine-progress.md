# 루틴 진행·상태 저장 및 Android 연동

상태: **PROPOSED / 사용자 선택에 따른 공동 검토용 구현**. 이 세션의 사용자 Master Prompt 정책 1~35와 원래 P0/P1/P2 우선순위를 기준으로 한다. 과거 외부 Master Prompt로 대체하지 않았다. 사용자가 명령 API·체크포인트 시간 계약 및 **새 시도 단독 목표 달성** 권장안을 선택했다. Android/DB 팀 FIXED 승인 완료를 의미하지 않는다.

## 기준·선행 변경

작업 브랜치 `feat/jaehui-routine-progress`, 시작 작업 트리 clean. HEAD·로컬 origin/main·실제 원격 main(`git ls-remote`) 모두 `55fb0da000e5cf48c2cc24cf99254205b4f5f0bb`다. PR #53의 실행 생성·스냅샷·슬롯·권한, #52의 루틴 관리 및 기존 기록 상세·통계·저장 수명주기를 재사용한다. 초기 fetch는 Git 메타데이터 쓰기 제한으로 실패했으며 이후 읽기 전용 원격 조회로 동일 커밋을 확인했다.

관련 기존 문서: [실행 기반](routine-execution.md), [루틴 관리](routine-management.md), [기록 상세](workout-record-details.md). 해당 문서의 미구현 설명은 당시 이력이며 이번 진행 구현의 상태는 이 문서와 실제 테스트를 따른다. 루트 docs의 backend-api-proposal은 후보 자료이며 이번 명령 이름·시간 계약을 이미 승인된 것으로 취급하지 않았다. backend-implementation-plan의 과거 루틴 우선순위가 원본과 다르면 사용자 원본 P0-2/P0-3을 우선한다.

## API 계약안

추가: `POST /api/v1/routine-executions/{executionId}/commands`, 성공 `200 Receipt`. 기존 실행 생성/조회 API는 유지하며 응답에 진행 정보를 추가한다. 기존 Auth/User/ExerciseRecord의 경로·DTO·candidate 정책은 변경하지 않는다.

모든 명령은 JWT, `X-Execution-Key`, `X-Execution-Authority-Version`을 요구한다. 소유권 확인 후 실행 키·현재 권한 세대 검증을 매번 수행하며 과거 명령 재응답도 이전 세대에는 거부한다. 기기 전환 자체는 P1 후속이다.

```json
{
  "commandId":"set-1-confirmation",
  "expectedRevision":1,
  "type":"CHECKPOINT_SET",
  "executionItemId":"0937c0ac-2561-479c-a8d8-b99e54dcff99",
  "attemptId":"3937c0ac-2561-479c-a8d8-b99e54dcff99",
  "set":{"setNumber":1,"status":"COMPLETED","repetitionCount":10,"holdDurationMs":null},
  "summary":null,
  "time":{"segmentId":"initial","reportedAt":"2026-11-10T01:00:10Z","elapsedMs":10000}
}
```

합성 예시다. 해당 실행의 initial.startedAt은 `2026-11-10T01:00:00Z`, 시도는 이미 시작됐고 revision=1이라고 가정한다. 실제 ID·revision·시각은 응답에서 가져온다.

응답 형태: `{commandId,acceptedRevision,execution}`. execution은 기존 상세 Response 전체에 다음 필드를 추가한 것이다. 아래는 진행 필드의 발췌 예시이며 전체 Response를 생략한 것이다.

```json
{
  "commandId":"set-1-confirmation","acceptedRevision":2,
  "execution":{
    "executionId":201,"revision":2,"status":"RUNNING",
    "currentItemId":"0937c0ac-2561-479c-a8d8-b99e54dcff99",
    "progress":{"processedItems":0,"achievedItems":0,"totalItems":3},
    "nextAction":"CONTINUE_ITEM","phase":"EXERCISING",
    "items":[{"executionItemId":"0937c0ac-2561-479c-a8d8-b99e54dcff99","status":"IN_PROGRESS",
      "attempts":[{"attemptId":"3937c0ac-2561-479c-a8d8-b99e54dcff99",
        "startedAt":"2026-11-10T01:00:00Z","startedActiveMs":0,
        "sets":[{"setNumber":1,"status":"COMPLETED","repetitionCount":10,"holdDurationMs":null}],
        "recordId":null,"endedAt":null}]}],
    "timeSegments":[{"segmentId":"initial","startedAt":"2026-11-10T01:00:00Z",
       "reportedAt":"2026-11-10T01:00:10Z","elapsedMs":10000,"closed":false}],
    "activeDurationMs":10000,"endedAt":null,"records":[]
  }
}
```

`commandId`: `[A-Za-z0-9._:-]{1,128}`, 실행 범위 영속 멱등 키. expectedRevision은 비음수 Long 필수. START_ITEM attemptId는 클라이언트가 생성·보존한 소문자 UUID 형식(36자)이며 동일 실행에서 재사용 불가다. type은 아래 enum, 관련 없는 set/summary/item/attempt 필드는 거부한다. 요약은 기존 ExerciseRecordCreateRequest 형태다.

| type | 추가 필드 | 동작 |
| --- | --- | --- |
| START_ITEM | 현재 executionItemId, 새 attemptId, time | 사용자 명시 시작. 대기 또는 중단된 항목에 새 시도 생성 |
| CHECKPOINT_SET | 현재 item/열린 attempt, set, time | 세트 번호 순서대로 완료 또는 현재 세트 부분 실적 보존 |
| COMPLETE_ITEM | 현재 item/열린 attempt, summary, time | 해당 시도 전체 목표 검증 후 기록·항목 완료 |
| PARTIAL_ITEM | 현재 item/열린 attempt, summary, time | 미달 실적 저장, 항목 부분 수행 확정 후 다음 항목 대기 |
| SKIP_ITEM | 현재 item, time | 한 번도 시작하지 않은 항목만 건너뜀. 기록 생성 없음 |
| TIME_CHECKPOINT | time | 운동/휴식 중 활성 시간 확정. 항목을 자동 시작하지 않음 |
| SUSPEND | time 또는 null, summary 선택, attemptId 선택 | 열린 시도 저장·닫기, 실행 슬롯 유지. 요약 없으면 확정된 세트만 저장 |
| RESUME | 새 segmentId·reportedAt·elapsedMs=0의 time | 온라인 권한 확인 후 새 시간 구간. 측정·세트는 자동 재개하지 않음 |
| ABORT | RUNNING이면 time 또는 null, SUSPENDED이면 time=null, summary 선택 | 진행 실적 보존·중도 종료·슬롯 해제. 미시작 항목은 WAITING 유지 |
| FINISH | time | 모든 항목 처리 후 전체/부분 완료 서버 판정·슬롯 해제 |

SUSPEND/ABORT의 summary는 열린 시도가 있을 때만 허용한다. attemptId를 주면 현재 시도와 일치해야 한다. 중단 상태의 ABORT는 이미 닫힌 시도에 새 요약을 붙이지 않는다. summary 없는 종료는 확정된 체크포인트로만 생성하며 추정 실적·점수·피드백을 만들지 않는다(score=null, feedbackCodes=[]).

부분 반복 운동 종료의 summary 예시(START_ITEM의 시각/활성시간 앵커가 위와 동일하고 스냅샷 목표가 2×10인 경우):

```json
{
  "exerciseType":"SQUAT","startedAt":"2026-11-10T01:00:00Z",
  "endedAt":"2026-11-10T01:00:15Z","durationMs":15000,
  "repetitionCount":13,"holdDurationMs":null,"score":null,"feedbackCodes":[],
  "sessionDetails":{"schemaVersion":1,
    "goal":{"setCount":2,"repetitionsPerSet":10,"holdDurationMsPerSet":null},
    "sets":[{"setNumber":1,"status":"COMPLETED","repetitionCount":10,"holdDurationMs":null},
            {"setNumber":2,"status":"PARTIAL","repetitionCount":3,"holdDurationMs":null}],
    "endReason":"PARTIAL_RECORD_SAVED"}
}
```

PLANK는 set과 summary에서 repetitionCount=null, holdDurationMs=실제 인정 ms다. 유지 시간은 시도의 실제 경과를 넘을 수 없다. 반복 운동은 holdDurationMs=null이며 0회/0ms와 미수집 null을 구분한다. 목표는 스냅샷과 같아야 하고 종료 사유는 GOAL_COMPLETED 또는 PARTIAL_RECORD_SAVED여야 한다. RECORD_DISCARDED·종료 사유 null은 루틴 저장에서 거부한다.

완료 세트는 재작성 불가다. 마지막 PARTIAL 세트만 실적을 늘리거나 COMPLETED로 바꿀 수 있으며, 다음 세트는 이전 세트 완료 후에만 받는다. 목표 이상 실적을 다음 세트로 이월하거나 같은 세트를 합산하지 않는다. 최종 summary는 모든 기존 체크포인트를 보존하며 아직 안 보낸 후속 세트/부분 실적을 추가할 수 있다. 체크포인트+요약을 두 번 더하지 않고 하나의 최종 목록으로 저장한다. 반복 합계의 Integer overflow, 유지 시간의 Long overflow를 차단한다.

## 상태·재개·집계

항목: WAITING / IN_PROGRESS / COMPLETED / SKIPPED / PARTIAL. 시도는 항목 내부 별도 ID·시작시각·세트·연결 recordId·종료시각으로 보존한다. 중단 후 IN_PROGRESS 항목의 마지막 시도는 닫혀 있으며 nextAction=START_ITEM이다. 세트 중간이나 이전 시도의 다음 세트로 자동 복원하지 않는다.

새 시도는 1세트부터 시작한다. 이전 시도는 실제 수행 이력/기록에는 남지만 새 시도의 목표 달성에 합산하지 않는다. 예: 2×10 목표에서 이전 시도 1세트 완료+중단, 새 시도 1세트 완료+부분 종료는 총 수행 20회지만 항목 PARTIAL/달성0이다. 새 시도가 독립적으로 2세트 모두 달성하면 항목 COMPLETED/달성1이다. 각 시도별 실제 수행 기록은 월간 실제 실적 통계에 각각 포함되며, 항목 달성률의 분자는 한 번만 증가한다.

SUSPEND 시 열린 시도에 전체 목표가 이미 확정되었다면 그 항목은 COMPLETED로 닫는다. 미달이면 IN_PROGRESS로 남겨 다시 시작할 수 있다. ABORT는 미달 진행 항목을 PARTIAL로 종결한다. 시작됐으나 0실적인 시도도 0실적 부분 기록으로 남긴다. 미시작/skip에는 기록이 없다. 중단/재개를 반복해도 닫힌 시도에서 기록을 다시 만들지 않는다.

운동 종료 뒤 다음 항목은 WAITING, phase=RESTING, nextAction=START_ITEM이다. 직전 스냅샷 항목의 restAfterMs로 Android 타이머를 표시하며 TIME_CHECKPOINT로 경과를 보존할 수 있다. 타이머 만료·조회·재개·세트 완료로 다음 운동을 자동 시작하지 않는다. 기존 운동 안의 세트 간 자유 휴식에는 서버 기한·자동 다음 세트·추가 목표를 도입하지 않는다.

실행: RUNNING → SUSPENDED → RUNNING, 또는 RUNNING → COMPLETED/PARTIALLY_COMPLETED, RUNNING/SUSPENDED → ABORTED. SUSPENDED는 종료 상태가 아니며 TTL/자동 만료가 없다. 홈 current와 삭제 가드는 활성/중단 슬롯을 계속 사용한다. 모든 항목 처리 후 FINISH를 명시 호출한다. 마지막 항목 완료만으로 슬롯을 자동 해제하지 않는다.

R34·35를 그대로 사용한다. 진행률=(COMPLETED+SKIPPED+PARTIAL 항목 수)/전체 항목 수, 달성률=COMPLETED 항목 수/전체 항목 수. 응답은 정수 분자/분모를 제공해 반올림 정책을 임의 확정하지 않는다. 같은 종목도 항목별 집계다. ABORT의 미시작 WAITING을 SKIPPED로 바꿔 진행률을 올리지 않는다. 하나라도 SKIPPED/PARTIAL이면 FINISH 결과는 PARTIALLY_COMPLETED다.

## 시간·강제 종료 계약

activeDurationMs는 서버 현재시각-startedAt이 아닌 확정된 활성 구간 elapsedMs 합계다. 초기 segmentId는 `initial`, 앵커는 생성 응답의 startedAt이다. 새 RESUME은 새 ID와 Android의 UTC 앵커, elapsedMs=0으로 구간을 시작한다. closed 구간을 다시 열거나 같은 ID를 재사용하지 않는다.

Android는 단조 시계로 구간 경과를 측정하고 checkpoint마다 **해당 구간 누적값**을 보낸다. 운동 준비·운동 내 pause·세트 자유 휴식·운동 간 휴식·종료 확인은 활성 구간 안에서 포함한다. 로그아웃/앱 종료는 구간을 닫고 재개 전 공백을 제외한다. reportedAt은 직전 확정보다 앞서거나 서버 수신 시각보다 미래일 수 없으며, elapsedMs는 감소할 수 없고 UTC 앵커·직전 보고 사이 경과를 초과할 수 없다. 시계 오차/역행 시400이며 임의로 값을 보정하지 말고 마지막 체크포인트 기준 중단·새 앵커로 온라인 재개한다. 서버 검증은 시간의 일관성 검증이며 오프라인 앱 생존 여부를 증명하지 않는다.

정상 SUSPEND/ABORT는 마지막 단조 시계값·UTC 경계와 최종 summary를 함께 보낸다. summary.startedAt은 START_ITEM 경계, endedAt은 이번 reportedAt, durationMs는 시도 시작 이후 활성 누적 차이와 같아야 한다. 실행 종료 endedAt은 DB Instant 정밀도에 맞춰 microsecond로 정규화한다. 개별 기록의 DTO/시간 정책은 변경하지 않는다.

앱 강제 종료 시 서버는 실제 종료시점을 알 수 없다. 재실행 후 앱은 먼저 인증·실행 권한·상태를 온라인으로 확인하고 이전 프로세스 큐를 순서대로 확정한다. 신뢰할 내구 체크포인트가 더 없으면 **time=null의 SUSPEND**로 마지막 서버 확정 경계만 닫은 후 RESUME한다. 마지막 확인 이후부터 재실행까지의 공백을 elapsed에 포함하지 않는다. 전송 가능한 내구 체크포인트가 있으면 해당 원래 시간·내용으로 먼저 재전송한다. 미보관 실적·시간을 서버가 보충하지 않는다. 장기 중단에도 기간 제한을 두지 않는다.

## 멱등·순서·원자성·오류

사용자 행 PESSIMISTIC_WRITE를 시작/수정/삭제/기록 저장과 공유한다. 소유권·권한·명령 재시도·revision·상태 검사 → 세트/시도 검증 → 기록 생성/연결 → 진행 JSON/슬롯 → flush → 영속 명령 receipt 저장이 한 트랜잭션이다. 기록/연결/receipt 실패 시 시간·세트·revision·슬롯도 rollback한다. 반환 receipt의 acceptedRevision은 해당 명령이 확정한 revision이다. 동일 명령은 첫 receipt 전체를 그대로 반환한다. 이후 현재 상태는 GET으로 조회한다. 아무 값도 바꾸지 않는 동일 세트/시간의 새 명령은 revision을 올리지 않을 수 있다.

동일 execution+commandId+동일 body는 종결 후에도 같은 receipt다. 다른 body는409 EXECUTION_COMMAND_CONFLICT. 현재 세대 검증은 재응답보다 먼저 하므로 강제 복구/전환 후 이전 세대는 replay도409 EXECUTION_AUTHORITY_STALE다. 새 명령의 오래된 revision은409 EXECUTION_REVISION_CONFLICT이며 역순을 버퍼링하거나 timestamp 우선으로 덮어쓰지 않는다. 현재 revision의 종결 후 새 명령은409 EXECUTION_TERMINAL이다.

| 상황 | 오류 |
| --- | --- |
| 없음/타인 실행 | 404 EXECUTION_NOT_FOUND |
| JWT 없음 / 잘못된 실행 키 | 기존401 / 403 EXECUTION_AUTHORITY_REQUIRED |
| 세대 불일치 | 409 EXECUTION_AUTHORITY_STALE |
| revision·명령 키 충돌 | 409 EXECUTION_REVISION_CONFLICT / EXECUTION_COMMAND_CONFLICT |
| 순서가 다른 항목/세트 | 409 EXECUTION_ITEM_ORDER / EXECUTION_SET_ORDER |
| 닫힌/다른 시도, 수정된 완료 세트 | 409 EXECUTION_ATTEMPT_CONFLICT / EXECUTION_SET_CONFLICT |
| 시작한 항목 skip, 남은 항목 finish | 409 EXECUTION_ITEM_STATE / EXECUTION_ITEMS_REMAIN |
| 체크포인트 유실·완료 명령과 목표 불일치 | 409 EXECUTION_SUMMARY_CONFLICT / EXECUTION_GOAL_CONFLICT |
| 중단 중 진행·실행 중 resume | 409 EXECUTION_NOT_RUNNING / EXECUTION_STATE_CONFLICT |
| 단위·null·형식·시간·목표·합계 오류 | 400 VALIDATION_ERROR |

기존 오류 `{code,message,timestamp}`를 유지한다. 5xx/timeout은 확정 미저장이 아니므로 같은 commandId·동결 body로 재시도한다. 데이터/권한 충돌은 로컬 충돌 자료를 남기고 현재 상태를 조회한다.

기록 candidate는 서버가 `routine:{executionId}:{attemptId}`로 생성하고 기존 owner+candidate 유일 제약을 재사용한다. Android는 이 candidate에 별도 POST/최종 미저장 discard를 호출하지 않는다. 기존 독립 운동 API는 자유 형식 candidate를 계속 지원하므로 예약 접두사를 악용하는 본인 요청의 출처를 서버가 추정하지는 않는다. 이미 닫힌 candidate와 충돌하면 기존409로 전체 명령이 rollback한다. 기존 독립 운동 POST로 루틴 실패를 우회 저장하지 않는다.

## DB 변경·실행 안내

- routine_executions: nullable progressPayload LOB JSON, nullable endedAt Instant 추가. progress JSON은 items/attempts/sets/segments로 구성한다. 기존 snapshot/start/권한 매핑과 슬롯 구조는 유지한다.
- routine_execution_commands: IDENTITY PK, execution_id FK, command_id varchar128, UNIQUE(execution_id,command_id), requestPayload/responsePayload LOB JSON. 비밀 실행 키/해시는 payload·receipt에 포함하지 않는다.
- 기존 실행에서 progressPayload가 null이면 스냅샷 기준 WAITING·0실적·초기 시간 구간으로 읽는다. 기존 기록 링크로 실적/목표 달성을 추정하지 않는다. 선행 버전은 공개 진행 명령이 없었다. 운영에 임의 fixture 상태가 있으면 DB 담당자가 별도 확인해야 한다.
- 기존 기록·연결·슬롯 제약을 재사용하고 삭제 cascade는 추가하지 않는다. 원본 삭제 후 snapshot/시도/기록/receipt를 유지한다. 정리 TTL을 새로 만들지 않는다.

공통 JPA 구현이며 MySQL/PostgreSQL별 서비스를 복제하지 않는다. 최종 DBMS/버전·migration 도구는 DB 담당자/팀 결정 전 TBD다. 외부 프로필은 validate이므로 새 테이블·컬럼·제약의 승인 migration/baseline이 먼저 필요하다. PostgreSQL LOB/OID와 MySQL 문자셋·commandId 대소문자 구분, 사용자 잠금·동시 요청·rollback·정밀도·실제 DB/프로세스 재시작 보존을 따로 검증한다. H2 파일 context 재개방은 실제 운영 재시작 검증이 아니다.

```bash
# backend/, Java 21
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew test --tests '*RoutineProgress*' --offline --console=plain
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew build --offline --console=plain
```

외부 DB 검증은 README의 명시적 create-drop 동의와 격리·폐기 가능한 DB 절차를 따른다. 일반 프로필의 validate를 create/update로 바꾸지 않는다. 이번에는 외부 DB 접속 자격 증명이 없으며 실제 MySQL/PostgreSQL 연결·잠금·영속 보존은 미실행이다.

## Android 인계

1. ApiTransport에 실행 키/권한 세대 헤더를 추가하고 계정별 비밀키·commandId·동결 body·attemptId·시간 앵커를 내구 저장한다. 현재 ApiClient는 JWT/X-Candidate-Id만 지원하며 루틴 DTO/Repository/큐는 아직 연결되지 않았다.
2. 현재 조회로 기존 시도·부분 실적·연결 기록을 보여준다. RESUME 뒤에는 새 START_ITEM과 새 운동 owner/측정 segment를 만들고 1세트부터 시작한다. 이전 완료 세트를 새 Runtime 목표에서 차감하지 않는다.
3. 세트 완료/현재 부분 checkpoint에는 Pose/Frame 대신 SetResult 요약만 보낸다. 마지막 미완료 세트도 PLANK acceptedHoldDurationMs 또는 반복 인정 횟수로 전달한다. 완료 checkpoint와 최종 Outcome을 두 번 합산하지 않는다.
4. 기존 GOAL_COMPLETED Outcome은 서버 저장 성공이 아니다. PARTIAL_RECORD_SAVED 이름도 루틴 명령 성공과 구분한다. 루틴에는 COMPLETE_ITEM/PARTIAL_ITEM/SUSPEND/ABORT receipt를 저장 확정으로 사용한다. RECORD_DISCARDED를 부분 저장으로 매핑하지 않고 루틴 중도 종료 시 저장 보존 흐름을 별도로 제공한다. 기존 Plank/반복 Mapper는 sessionDetails를 보내지 않으므로 루틴 전용 adapter가 목표/세트/종료 사유를 구성해야 한다.
5. 로그아웃은 측정을 중단하고 SUSPEND를 확정하거나 계정 귀속 내구 큐에 보관한 뒤 기존 Auth logout을 호출한다. 기존 logout은 refresh token 폐기이며 실행 키/측정 경계를 받지 않아 서버가 자동 중단하지 않는다. 오프라인 실패 시 UI를 멈추고 큐를 보존한다. 다른 계정에서 읽거나 전송하지 않는다.
6. 연결이 끊긴 현재 프로세스는 로컬에서 계속 측정할 수 있으나 새 실행 생성은 온라인이다. 의존 명령은 순차 전송하고 앞 명령 receipt의 revision을 다음 명령에 반영한다. 최초 전송한 body는 응답 유실 때 바꾸지 않는다. 아직 전송하지 않은 논리 이벤트는 앞 명령 확정 후 동결한다. 주기적인 TIME_CHECKPOINT와 부분 요약을 내구 보관해 강제 종료 손실 구간을 줄인다.
7. 앱 재실행 시에는 온라인 상태/권한 확인 전에 카메라 측정을 재개하지 않는다. 오래된 권한/종결/revision 충돌은 로컬 자료를 자동 삭제하지 않는다. 정상 권한 전환의 동기화 증명·강제 복구·충돌 관리 UI·WorkManager는 P1/Android 후속이며 이번 구현으로 완료되지 않는다.
8. 휴식 타이머 완료 시 사용자 시작을 기다린다. 단일 운동 세트 간 자유 휴식은 기존 Runtime을 유지한다. 홈 상단 current에서 SUSPENDED·기존 실적·nextAction을 표시한다.

## 원본 요구사항별 경계

| 정책 | 이번 상태·남은 의존성 |
| --- | --- |
| R01 | 선행 scope=ITEM/ROUTINE 실행에 이번 진행 명령 공통 지원. Android 선택 UI 후속 |
| R02/R08/R09 | 선행 CRUD/템플릿/복사 유지. 승인 템플릿 콘텐츠·선정 DB 운영 저장 후속 |
| R03/R07 | 수동 시작·운동 간 RESTING 구현. 타이머 UI·기존 자유 휴식 연결 Android 후속 |
| R04/R05/R10 | 중도 종료·skip·부분 기록·실행 연결 원자 처리 구현 |
| R06 | 스냅샷 항목별 진행, 같은 종목 중복 유지 |
| R11/R12 | 중단된 시도 보존·명시 재시작·서버 위치 저장 구현. 앱 복원 UI 후속 |
| R13 | P1 권한 전환 API 미구현, 각 진행 명령 세대 검사 구현 |
| R14/R16 | 선행 단일 슬롯·스냅샷 유지, 실제 suspend/end와 연계 |
| R15 | 건너뜀/부분 수행은 PARTIALLY_COMPLETED |
| R17/R18 | 실제 진행/중단 삭제 차단·종결 후 삭제/연결 기록 보존 |
| R19 | 세트·운동·skip·시간 checkpoint 원자 저장 구현. Android 자동 호출 후속 |
| R20/R21 | 서버 동일 명령 재전송 지원. Android 내구 큐/WorkManager 미구현 |
| R22/R23 | 정상 전환 증명·강제 복구 P1 미구현 |
| R24/R25 | 선행 온라인 생성/권한 검증 및 재개 명령 제공. Android 오프라인 실행/재실행 가드 후속 |
| R26 | 진행 명령에서 오래된 세대 차단. 강제 복구 endpoint는 미구현(세대 회전 fixture 검증과 구분) |
| R27/R28/R29 | Backend 소유권·충돌 응답 제공. 충돌 영역·사용자 삭제·계정별 로컬 보관 Android 후속 |
| R30/R31/R32 | SUSPEND/RESUME·시간 구간·무기한 슬롯 구현. 실제 로그아웃/프로세스 종료 보고 Android 연결 후속 |
| R33 | current에서 항목/시도/실적/상태/nextAction 제공. 홈 UI 후속 |
| R34/R35 | 원래 분자/분모·부분 수행 저장·달성 제외 구현 |

P0-1 기존 API는 보존, P0-2 선행 기능 유지, 이번 P0-3 진행 서버 구현을 검증한다. P1 DB 운영 연결·기기 전환 및 P2 통계 확장·목표·이메일·운영 보안은 원본 범위를 유지하며 이번 완료 주장에 포함하지 않는다. 실제 검증 결과와 PR 초안은 [검증 보고서](routine-progress-verification.md)에 기록한다.
