# 날짜 필터·달력·월간 요약 API 검토안

상태: **PROPOSED / 서버 검토 구현**, 팀 공동 계약 FIXED 승인 아님. 기준은 이번 대화의 Master Prompt P0-1이다. 기존 조사 문서의 제안을 승인된 계약으로 간주하지 않으며 원본 정책 1~35와 P0/P1/P2를 유지한다. `docs/backend-implementation-plan.md`의 기록·루틴 P1/기기 전환 P2 분류와 달리 원본은 각각 P0/P1이며 원본을 우선한다.

## 현재 동작과 계약 선택

Android `RecordsViewModel`은 모든 목록 페이지를 받아 `startedAt.atZone(zone)`의 날짜로 월/날짜를 나눈다. `zoneProvider` 기본값은 기기 `ZoneId.systemDefault()`다. 월 횟수는 저장 record 수, 운동 종류는 distinct exerciseType이며 완료 세트는 현재 null이다. 서버 API를 사용하는 Android 변경은 아직 없다.

`docs/workout-record-pending-decisions.md` C-01/C-03과 위 앱 동작을 바탕으로 다음을 검토 구현했다. 공동 계약 채택 시 Android/Backend/DB가 함께 검토해야 하며 이 문서로 승인 완료를 선언하지 않는다.

| 항목 | 검토 구현 기준 | 대안 및 영향 |
| --- | --- | --- |
| 날짜 귀속 | 저장된 `startedAt`의 요청 시간대 LocalDate | endedAt/createdAt 기준은 현재 Android 달력과 날짜가 달라짐 |
| 시간대 | 요청에 명시한 IANA TZDB ID, 예: Asia/Seoul, America/New_York, UTC | 사용자 프로필/서비스 고정 시간대는 별도 결정·저장이 필요. 기본 시간대를 임의 확정하지 않음 |
| 날짜 범위 | 시작일·종료일 모두 포함, 서버 내부 `[시작일 시작 UTC, 종료일 다음날 시작 UTC)` | 종료일 배타 방식과 혼용하면 마지막 날 기록 누락 |
| 포함 기록 | 저장된 개인 운동 기록 전체. 부분 수행·0실적·0경과 포함 | 목표 완료만 집계하면 과거 사유 미수집 기록의 처리와 Android 표시가 달라짐 |
| 월·일 경계 | 요청 시간대의 달력 날짜. UTC 원본은 유지 | 고정 24h 덧셈은 DST/날짜 건너뛰기에서 오류 |
| 루틴 | 운동 기록 행만 집계, 루틴 전체 실행 헤더는 합산하지 않음 | 루틴 1회와 하위 운동 N회를 더하면 이중 집계. 실제 연결 검증은 후속 게이트 |

밤을 넘긴 운동도 시작 날짜에 전체 경과·실적을 귀속하며 날짜별로 시간을 나누지 않는다. `durationMs`는 기존 개별 세션 경과(일시정지·운동 내 휴식 포함)를 그대로 합산하며 루틴 전체 활성 시간으로 재정의하지 않는다.

## endpoint와 호환성

모두 Bearer JWT와 현재 활성 사용자 검사, 사용자 소유권을 적용한다. UTC ISO-8601/ms·JSON camelCase·기존 오류 형식을 유지한다.

| Method / 경로 | 파라미터 | 응답 |
| --- | --- | --- |
| GET `/api/v1/exercise-records` | 기존 page/size, 선택 startDate/endDate/timezone 3개를 함께 지정 | 기존 ExerciseRecordPage, 200 |
| GET `/api/v1/exercise-records/calendar` | month=`yyyy-MM`, timezone 필수 | ExerciseRecordCalendar, 200 |
| GET `/api/v1/exercise-records/monthly-summary` | month=`yyyy-MM`, timezone 필수 | ExerciseRecordMonthlySummary, 200 |

- 기존 날짜 파라미터 없는 기본 목록 호출·page=0/size=20(1~100)·startedAt DESC/id DESC·페이지 메타데이터·상세 JSON 형태를 보존한다.
- 목록 필터는 세 파라미터 중 하나라도 있으면 모두 필요하다. timezone만 보내거나 날짜 한쪽만 보내면 400이다. 단일 날짜는 startDate=endDate로 요청한다.
- 날짜는 `yyyy-MM-dd`, 월은 `yyyy-MM`, 연도는 0001~9999다. 잘못된 날짜/월·역순 범위·빈 값·필수 값 누락·잘못된 zone·숫자 offset(`+09:00`)은 400 VALIDATION_ERROR다. UTC는 허용한다. 시간대 ID의 별칭도 JDK TZDB 목록에 있으면 허용하며 서버가 기기 시간대를 추측하지 않는다.
- 범위의 일수 상한은 이번에 새 제품 정책으로 확정하지 않았다. 목록은 페이지 조회이며 월별 API는 한 달 범위만 읽는다. 운영 제한은 실측 및 공동 검토가 필요하다.
- DST gap/overlap은 `LocalDate.atStartOfDay(zone)`로 처리한다. 날짜가 통째로 건너뛰어진 지역 날짜는 UTC 구간 길이 0으로 빈 조회가 된다. 월 초/말 경계도 같은 함수를 사용한다.
- 조회는 각각의 요청 기준이다. 서로 다른 목록·달력·요약 요청 사이에 저장이 발생하면 결과가 달라질 수 있고, 기존 offset 페이지가 이동할 수 있다. 세 endpoint 사이의 단일 snapshot/revision을 보장하지 않는다.
- POST/후보 상세 계약·점수·FeedbackCode·저장 종결 정책은 변경하지 않았다.

### 날짜 범위 목록

```http
GET /api/v1/exercise-records?startDate=2024-02-01&endDate=2024-02-29&timezone=Asia%2FSeoul&page=0&size=20
Authorization: Bearer <access-token>
```

응답 필드는 기존 `content/page/size/totalElements/totalPages` 그대로이며 content에는 기존 ExerciseRecordResponse를 반환한다. 아래는 빈 범위 예시다.

```json
{"content":[],"page":0,"size":20,"totalElements":0,"totalPages":0}
```

### 달력 날짜 표시

```http
GET /api/v1/exercise-records/calendar?month=2024-02&timezone=Asia%2FSeoul
Authorization: Bearer <access-token>
```

```json
{
  "month":"2024-02",
  "timezone":"Asia/Seoul",
  "days":[
    {"date":"2024-02-01","workoutCount":3},
    {"date":"2024-02-29","workoutCount":1}
  ]
}
```

기록이 있는 날짜만 날짜 오름차순으로 반환한다. 빈 달은 days=[]다. 달력 선택일의 상세 목록은 같은 timezone으로 startDate=endDate 필터를 사용한다. 예시는 합성 데이터이며 실제 앱 연동 결과가 아니다.

### 월간 요약

```http
GET /api/v1/exercise-records/monthly-summary?month=2024-02&timezone=UTC
Authorization: Bearer <access-token>
```

```json
{
  "month":"2024-02",
  "timezone":"UTC",
  "totals":{
    "workoutCount":5,
    "workoutDays":2,
    "exerciseKinds":4,
    "totalDurationMs":7600,
    "totalRepetitions":19,
    "totalHoldDurationMs":30000,
    "completedSetCount":null,
    "knownCompletedSetCount":2,
    "recordsWithSetDetails":3,
    "recordsWithoutSetDetails":2
  }
}
```

| totals 필드 | 정의 |
| --- | --- |
| workoutCount | 해당 UTC 범위에 속한 사용자 exercise_records 행 수. 같은 종목도 각각 센다 |
| workoutDays | startedAt을 요청 시간대로 변환한 서로 다른 날짜 수 |
| exerciseKinds | 수신된 지원 exerciseType 종류 수 |
| totalDurationMs | 실제 durationMs의 합. 시각 차이·목표로 재계산하지 않음 |
| totalRepetitions | 반복 운동의 실제 repetitionCount 합, Long |
| totalHoldDurationMs | PLANK의 실제 holdDurationMs 합, Long ms |
| knownCompletedSetCount | 실제 수집된 sets에서 status=COMPLETED인 행 수. PARTIAL·목표 세트는 제외 |
| recordsWithSetDetails | sets가 null이 아닌 기록 수. 수집된 빈 배열 []도 포함 |
| recordsWithoutSetDetails | 상세 없음 또는 sets=null인 기록 수. 목표만 있다고 세트를 수집한 것으로 간주하지 않음 |
| completedSetCount | 미수집 기록이 하나라도 있으면 null. 전부 수집됐으면 knownCompletedSetCount와 같음 |

빈 달은 집합의 합계가 실제 0이므로 모든 수치 및 completedSetCount가 0이다. 반면 미수집 기록이 있으면 knownCompletedSetCount=0이더라도 completedSetCount=null이며 UI에서 전체 0세트로 표시하면 안 된다. 과거 목표·완료 사유를 추정하지 않는다. 혼합 운동 합계에서 적용되는 운동이 없으면 해당 총합은 빈 합의 0이며, 개별 기록의 미적용 null을 바꾸는 것은 아니다.

합계는 `Math.addExact`로 Long overflow를 감지한다. 저장된 유효한 수치들의 합이 응답 Long 범위를 초과하면 음수/잘린 합계 대신 기존 500 INTERNAL_SERVER_ERROR로 전체 요청이 실패한다. 새 overflow 오류 코드나 포화 계산 정책은 확정하지 않았다.

## Android 인계 및 공통 계약 상태

- 현재 Android는 새 날짜 필터·달력·월간 API를 호출하지 않는다. 기존 전체 페이지 조회와 로컬 집계를 유지해도 기본 호출은 동작한다. 실제 앱 자동 테스트·기기·HTTPS 연동은 이번 범위에서 실행하지 않았다.
- 전환 시 `zoneProvider().id`를 명시하고 월·선택 날짜·요약의 모든 요청에서 같은 zone을 사용한다. 시간대가 바뀌면 기존 응답을 그대로 섞지 말고 세 요청을 다시 갱신해야 한다.
- UI workouts ← workoutCount, exerciseKinds ← exerciseKinds. completedSets는 nullable completedSetCount를 우선 사용하며 필요하면 알려진 합계/미수집 수를 별도 표시한다. known 합계를 전체 합계로 바꾸지 않는다.
- 새 명세와 필드명·포함 정책은 팀 검토 대상이다. 기존 공유 `docs/api-contract.md`와 pending-decisions의 과거 “미구현” 설명을 팀 승인/FIXED로 자동 변경하지 않았다. 이 브랜치의 구현 상태는 코드와 [검증 보고서](workout-record-statistics-verification.md)를 따른다.
- DB 쿼리·인덱스·루틴 연결 후 중복 방지 검증은 [DB 검토 문서](workout-record-statistics-db.md)를 따른다.
