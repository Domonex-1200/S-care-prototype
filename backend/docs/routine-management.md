# 루틴 관리 API·DB·Android 인계

> 후속 구현: 실제 항목/세트·중단/재개·종료 흐름은 [루틴 진행](routine-progress.md)을 참조한다. 아래 미구현 설명은 이 문서 작성 당시 이력이다.

상태: **PROPOSED / 공동 검토용 구현**. 사용자 제공 Master Prompt의 P0-2를 기준으로 한다. 사용자는 이번 경로·DTO·입력 제한 권장안으로 공동 검토 진행을 선택했다. Android/DB 팀 FIXED 승인 완료를 뜻하지 않는다. 원본 정책 1~35·P0/P1/P2는 유지한다.

## 기준 및 이번 범위

작업 시작 시 브랜치 `feat/jaehui-routine-management`, 작업 트리 clean, HEAD와 origin/main 및 실제 원격 main은 `409111178b61d1b98e2c6df7bd5d440de05af3fe`였다. 상세/통계/저장 수명주기 PR #49~#51이 포함된다. 기존 Auth/User/ExerciseRecord·Android 호출은 유지한다. 새 의존성·Security 설정·기본 DB 프로필 변경은 없다.

루틴 CRUD·템플릿/복사·revision·입력 검증을 구현한다. 실행/체크포인트/스냅샷 저장·기기 전환은 후속 P0-3/P1이다. 과거 backend-implementation-plan의 루틴 P1 분류보다 사용자 원본 P0-2를 우선한다. 과거 backend-api-proposal의 이름과 revision 후보를 참고했으며 실제 wire 세부는 아래 새 검토안이다.

## API 및 DTO

모든 경로는 `/api/v1`, JWT 필수다. 기본 템플릿도 현재 기존 Security 정책과 동일하게 인증한다. 오류는 기존 `{code,message,timestamp}`다. Entity는 응답에 노출하지 않는다.

| Method / 경로 | 요청 | 성공 |
| --- | --- | --- |
| GET `/routine-templates?page=0&size=20` | 목록 query | 200 TemplatePage |
| GET `/routine-templates/{templateId}` | 없음 | 200 TemplateResponse |
| POST `/routine-templates/{templateId}/copies` | `{name,sourceRevision}` | 201 RoutineResponse + Location |
| POST `/routines` | RoutineWriteRequest, expectedRevision 생략/null | 201 RoutineResponse + Location |
| GET `/routines?page=0&size=20` | 목록 query | 200 RoutinePage |
| GET `/routines/{routineId}` | 없음 | 200 RoutineResponse |
| PUT `/routines/{routineId}` | RoutineWriteRequest, expectedRevision 필수 | 200 최신 RoutineResponse |
| DELETE `/routines/{routineId}?expectedRevision=0` | 본문 없음 | 204 |

두 목록은 `{content,page,size,totalElements,totalPages}`, 기본 page=0/size=20, page>=0, size=1~100, id DESC다. 개인 목록은 본인·미삭제 행만, 템플릿 목록은 published=true만 제공한다. 없는/타인/삭제된 개인 루틴은 모두 404 ROUTINE_NOT_FOUND다. 없는/비공개 템플릿은 404 ROUTINE_TEMPLATE_NOT_FOUND다.

### 생성·수정

```http
POST /api/v1/routines
Authorization: Bearer <access-token>
Content-Type: application/json

{
  "name":"내 운동 루틴",
  "items":[
    {"exerciseType":"SQUAT","goal":{"setCount":3,"repetitionsPerSet":10,"holdDurationMsPerSet":null},"restAfterMs":60000},
    {"exerciseType":"SQUAT","goal":{"setCount":2,"repetitionsPerSet":8,"holdDurationMsPerSet":null},"restAfterMs":60000},
    {"exerciseType":"PLANK","goal":{"setCount":2,"repetitionsPerSet":null,"holdDurationMsPerSet":30000},"restAfterMs":0}
  ]
}
```

응답 예시(아래 ID·시각은 합성 예시):

```json
{
  "routineId":101,"revision":0,"name":"내 운동 루틴",
  "sourceTemplateId":null,"sourceTemplateRevision":null,
  "items":[
    {"routineItemId":"a8a1ae72-3f22-43ef-bd58-88b44e71ad49","position":1,"exerciseType":"SQUAT","goal":{"setCount":3,"repetitionsPerSet":10,"holdDurationMsPerSet":null},"restAfterMs":60000},
    {"routineItemId":"0b77c9ec-f8c3-4ae8-b07e-10e4b3c58614","position":2,"exerciseType":"SQUAT","goal":{"setCount":2,"repetitionsPerSet":8,"holdDurationMsPerSet":null},"restAfterMs":60000},
    {"routineItemId":"884bdac7-c4df-4117-9b25-e3f36c06e91d","position":3,"exerciseType":"PLANK","goal":{"setCount":2,"repetitionsPerSet":null,"holdDurationMsPerSet":30000},"restAfterMs":0}
  ],
  "createdAt":"2026-11-10T01:00:00.123456Z","updatedAt":"2026-11-10T01:00:00.123456Z"
}
```

- name: Java UTF-16 단위 1~100자. 공백뿐인 이름·앞뒤 공백·제어 문자는 거부하고 서버가 임의로 trim하지 않는다.
- items: 1~100개, null 항목 금지. 빈 초안은 저장하지 않는다. 100개 제한은 요청·DB 작업량 제한이며 운동 안전 기준이 아니다.
- exerciseType: SQUAT/LUNGE/PUSH_UP/PLANK. goal과 restAfterMs는 필수다.
- setCount는 양수다. 반복 운동은 repetitionsPerSet이 양수 Integer, holdDurationMsPerSet=null이다. PLANK는 repetitionsPerSet=null, holdDurationMsPerSet이 양수 Long/ms다. null을 0으로 변환하지 않는다.
- 반복 운동의 setCount×repetitionsPerSet은 Integer 범위, PLANK의 곱은 Long 범위다. 기존 Android 목표 모델과 같은 수치 조건을 사용하며 임의의 의학적 상한을 만들지 않는다.
- restAfterMs는 비음수 Long/ms다. 운동 사이 휴식 설정이며 타이머 종료 시 자동 시작을 뜻하지 않는다. 마지막 항목에도 설정값을 보존하며 실행 시 마지막 휴식을 사용하는지는 실행 UI에서 처리한다.

PUT은 전체 교체다. 항목 추가는 routineItemId 생략/null, 유지할 항목은 GET의 routineItemId 지정, 삭제할 항목은 배열에서 제외한다. 배열 순서가 유일한 순서 입력이며 서버가 position을 1부터 연속 부여한다. 요청의 position으로 순서를 제어하지 않는다. 서버 발급 ID가 아닌 값·다른 루틴 ID·삭제된 항목 ID·중복 ID는 400 VALIDATION_ERROR다. 생성 POST에서는 모든 항목 ID를 생략한다. 같은 종목도 별도 ID와 position으로 구분하며 종목별로 합치지 않는다.

예를 들어 revision=0인 위 루틴에서 PLANK만 남기는 PUT 본문은 다음과 같다.

```json
{"name":"플랭크 중심","expectedRevision":0,"items":[{"routineItemId":"884bdac7-c4df-4117-9b25-e3f36c06e91d","exerciseType":"PLANK","goal":{"setCount":2,"repetitionsPerSet":null,"holdDurationMsPerSet":30000},"restAfterMs":0}]}
```

성공 시 revision=1, PLANK 항목 ID는 그대로이고 position=1이다. 별도 항목 편집 endpoint 대신 전체 교체를 사용해 중간의 불완전한 정의·순서가 저장되지 않도록 한다.

### 복사·템플릿

```http
POST /api/v1/routine-templates/1/copies
Authorization: Bearer <access-token>
Content-Type: application/json

{"name":"내 복사본","sourceRevision":0}
```

템플릿 응답은 `{templateId,revision,name,items}`이며 item 구조는 개인 응답과 같다. 복사 응답은 신규 routineId/revision=0, 별도 신규 routineItemId, sourceTemplateId/sourceTemplateRevision을 가진다. 목표·휴식·순서를 값으로 복사하며 원본 항목 객체/테이블을 공유하지 않는다. 개인 수정/삭제는 템플릿을 변경하지 않는다. 이후 템플릿 내용 변경도 기존 개인 복사본을 변경하지 않는다. 복사 시 sourceRevision이 현재 템플릿과 다르면 409 ROUTINE_REVISION_CONFLICT다. 복사는 새 리소스 생성이므로 POST를 반복하면 여러 복사본이 생성된다. 생성·복사 응답 유실에 대한 멱등 키는 이번에 구현하지 않았다.

**운영 콘텐츠:** 기획 승인된 기본 루틴·목표 수치가 아직 제공되지 않았다. 서버 시작 시 demo를 자동 삽입하지 않는다. 따라서 빈 DB에서는 기본 템플릿 목록이 빈 배열인 것이 정상이다. 테스트용 template fixture는 src/test에서만 생성하며 제품 추천 루틴이 아니다. 운영 기본 루틴 제공은 승인 콘텐츠·DB import 후 완료된다. 공개 템플릿 편집/삭제 API는 제공하지 않는다. 승인 콘텐츠 import는 revision과 published 및 item 전체를 한 트랜잭션에서 처리하고 복사와 동일 템플릿 행 잠금 규칙을 지켜야 한다.

## 충돌·트랜잭션·삭제

- 수정/삭제는 클라이언트가 마지막으로 읽은 revision을 명시한다. 누락/음수는 400, 불일치는 409 ROUTINE_REVISION_CONFLICT다. 실패 시 최신 GET을 받아 명시적으로 병합·재편집한다. 서버가 이전 요청을 강제로 덮어쓰지 않는다.
- 모든 개인 쓰기는 기존 운동 기록과 동일한 users 행 PESSIMISTIC_WRITE를 먼저 잡는다. 검사·항목 교체·revision 변경은 같은 트랜잭션이다. JPA @Version을 함께 사용하고 응답 전 flush로 최신 revision을 얻는다. 같은 revision의 동시 수정은 하나 성공·나머지 409다. 수정/삭제 경합은 수정 선행이면 삭제 409, 삭제 선행이면 수정 404다.
- 복사 잠금 순서는 사용자 → 템플릿 PESSIMISTIC_READ다. 직접 콘텐츠 import도 같은 템플릿 잠금 규칙을 따라야 한다. 여러 사용자 복사 때 템플릿 read lock이 실제 DB에서 어떻게 처리되는지는 별도 검증한다.
- 삭제는 deletedAt을 기록하고 revision을 증가시키는 논리 삭제다. 개인 목록·상세·수정에서 사라지며 재삭제는 404다. 루틴·항목을 물리 삭제하거나 ExerciseRecord를 cascade 삭제하지 않는다. 현재 복구/정리/TTL API는 없다.
- **R18 부분 구현:** RoutineDeletionGuard가 같은 사용자 잠금/트랜잭션 내부에서 호출된다. 현재 실행 Entity/Repository/API 및 production guard provider가 없다. 따라서 실제 활성/재개 대기 실행의 존재 검사는 아직 작동하지 않는다. test-only provider로 차단/rollback 연결만 검증했다. 이를 실제 실행 삭제 방지 완료로 표현하지 않는다.
- P0-3에서는 활성/재개 대기 조회 guard provider를 등록하고 생성·재개·완료·중도 종료도 같은 사용자 잠금을 사용해야 한다. 삭제와 실행 시작의 동시 요청을 검증하고, 삭제된 루틴의 신규 시작을 거절해야 한다. 실행은 없는데 가짜 활성 테이블·production no-op 대역을 추가하지 않았다.
- 기존 ExerciseRecord와 연결된 FK/새 필드는 이번에 없다. 기존 기록 보존 테스트는 실제 독립 운동 기록을 대상으로 한다. 루틴에 연결된 과거 실행·개별 기록 보존 검증은 실행 모델 구현 후 필수다.

## DB 모델·스냅샷 인계

| 테이블 | 매핑·역할 |
| --- | --- |
| routines | Long IDENTITY PK, owner_id FK users, @Version revision, name varchar(100), source_template_id/revision nullable, created_at/updated_at/deleted_at Instant |
| routine_items | routine_id FK, item_id UUID문자열(36), item_position, exercise_type, set_count, repetitions_per_set nullable, hold_duration_ms_per_set nullable, rest_after_ms. UNIQUE(routine_id,item_id) |
| routine_templates | 별도 IDENTITY PK, revision, name, published. 사용자 소유 원본과 분리 |
| routine_template_items | template_id FK, 나머지 목표/항목 구조 동일, UNIQUE(template_id,item_id) |

RoutineItem은 JPA ElementCollection 값으로 공유한다. 수정 시 컬렉션 행을 재작성할 수 있지만 유지한 item ID는 그대로다. 수가100 이하인 작은 정의를 원자적으로 교체하는 단순성을 우선했다. 대규모 dirty diff/대량 순서 갱신 최적화는 추가하지 않았다. 인덱스 ix_routine_owner_deleted_id(owner_id,deleted_at,id)는 JPA 매핑에 선언한다. 실제 외부 DB 생성 여부·실행계획은 별도다.

source_template_id/revision은 복사 출처를 기록하는 값이며 의도적으로 template FK/cascade가 아니다. 출처 삭제/비공개가 개인 데이터 삭제로 이어지지 않는다. DB 담당자는 이 provenance 값 정책을 검토해야 한다. 현재 사용자는 논리 탈퇴하며 물리 계정 정리 정책은 별도다.

향후 execution은 시작 시 이름·원본ID/revision·항목ID/순서·종목·목표·휴식을 독립적인 스냅샷으로 저장해야 한다. live routine_items를 execution의 FK 대상으로 삼으면 원본 항목 삭제/교체에 이력이 의존하므로 금지한다. 실행의 sourceRoutineId는 추적용이며 삭제cascade를 두지 않는다. 원본 편집은 다음 실행부터 반영된다. 지금은 immutable 응답 값의 변경 독립성까지만 검증하며 **실제 실행 스냅샷 Entity 저장은 미구현**이다.

DB 담당 후속: DBMS/버전·migration 도구 결정 후 위 4개 테이블과 제약/인덱스 baseline·upgrade를 준비한다. 외부 mysql/postgresql 프로필은 validate이므로 준비되지 않은 스키마의 기동 실패가 정상이다. UTC Instant 정밀도·collection 재작성·unique·사용자/템플릿 잠금·교착/timeout·rollback·다중 서버·실DB 재시작 보존을 검증한다. 자동 DDL update를 운영 migration으로 사용하지 않는다.

## 실행·검증 및 Android

```bash
# backend/, Java21
env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew test --tests '*RoutineManagement*' --console=plain
env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew build --console=plain
```

외부 격리DB 검증은 기존 README의 폐기 가능한 빈 DB 절차를 사용한다. dbMappingTest에 RoutineManagementIntegrationTests를 추가했다. 실행 시 create-drop이므로 운영/공유DB를 지정하지 않는다.

```bash
DB_TEST_PROFILE=mysql DB_TEST_ALLOW_SCHEMA_CREATE=true bash ./gradlew dbMappingTest
DB_TEST_PROFILE=postgresql DB_TEST_ALLOW_SCHEMA_CREATE=true bash ./gradlew dbMappingTest
```

위 외부 명령은 실행 안내이며 성공 증거가 아니다. 로컬 파일 H2는 같은 JVM에서 Spring context/EMF/커넥션 풀을 종료하고 새 context로 파일을 여는 검증이다. 서버/DB 프로세스 재시작·실DB·Android 기기 검증과 구분한다. 기본 H2 인메모리 설정은 그대로이며 종료 후 데이터 보존을 제공하지 않는다.

Android에는 새 Routine DTO/Api/Repository와 편집·복사 화면 연결이 필요하다. 미수집 목표를 추정하지 않고 item ID/배열순서/revision을 유지해야 한다. 409에서 자동 덮어쓰기나 POST 재생성을 하지 않는다. 기존 RepetitionWorkoutGoal/PlankWorkoutGoal로 항목 목표를 변환할 수 있지만 루틴 전체 실행·부분 종료·휴식·재개 UI는 P0-3와 별도 연계한다. 기존 운동 결과 Mapper·save candidate·Outcome은 변경하지 않았다.

## 요구사항 상태와 의존성

| 요구사항 | 상태 |
| --- | --- |
| 개인 CRUD·항목 추가/삭제/순서·중복 종목·목표·소유권·수정 충돌 | Backend 구현·H2 로컬 검증 완료 |
| R02/R08 기본 템플릿 조회·복사 | API/DB 구현. 승인된 제품 콘텐츠가 없어 실제 추천 루틴 제공은 부분 완료 |
| R09 계정 저장 | 공통 JPA 구현. 기본 메모리/선정 DB 영속 보장은 구분 |
| R16 실행 스냅샷 | 값 복사와 관계 설계 인계. 실제 실행 스냅샷 미구현 |
| R17 삭제 후 과거 이력 | 논리 삭제·기존 운동 기록 보존 구현. 루틴 실행/연결 기록 검증은 미완료 |
| R18 활성 실행 삭제 제한 | guard 연결점·대역 검증. 실제 실행 조회/동시 시작 검증 미완료 |
| 나머지 정책 1~35·P0-3·P1·P2 | 범위 유지, 이번 작업으로 완료/축소/재분류하지 않음 |

실제 결과·변경 파일·PR 초안은 [검증 보고서](routine-management-verification.md)를 참조한다. 구현 단계에서는 Git 발행을 수행하지 않았으며 후속 사용자 요청에 따라 관련 파일만 커밋·일반 push한다. PR 생성·병합은 사용자가 직접 수행한다.
