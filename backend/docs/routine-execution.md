# 루틴 실행 생성·조회·스냅샷·단일 슬롯

> 후속 구현: 실제 항목/세트·중단/재개·종료 흐름은 [루틴 진행](routine-progress.md)을 참조한다. 아래 미구현 설명은 이 문서 작성 당시 이력이다.

상태: **PROPOSED / 공동 검토용 구현**. 사용자 제공 Master Prompt의 P0-3 중 이번 실행 기반 작업이다. 사용자는 단독 항목도 같은 활성 슬롯을 사용하고 아래 API·별도 실행 키 방식을 공동 검토하는 권장안을 선택했다. 팀 FIXED 승인 완료를 뜻하지 않는다. 원본 정책 1~35·P0/P1/P2를 유지한다.

## 선행 상태와 범위

시작 브랜치 `feat/jaehui-routine-execution`, 작업 트리 clean. HEAD·origin/main·실제 원격 main은 모두 `7819907ed0d728da5bdf757616495af56c3d0eb9`였다. 루틴 관리 PR #52와 저장 수명주기 등 선행 변경을 포함한다. 기존 Auth/User/ExerciseRecord 및 Android 소스·Security 설정·의존성은 유지한다.

이번에 구현: 시작 멱등성, 실행 스냅샷, 현재/이력/상세, 계정 슬롯, 실행 권한 확인, 실제 슬롯 기반 루틴 삭제 가드, 기존 기록 연결 내부 서비스와 조회.

미구현: 항목/세트 상태 전이·체크포인트, 실제 suspend/resume/end API, 시간 누적, 기기 전환/강제 복구, Android UI/큐. 이번 API가 생성한 슬롯을 HTTP로 종료·해제하는 기능은 아직 없으므로 사용자 앱 연동·운영 적용에는 후속 종료 흐름이 필요하다. 테스트에서 중단·종료·권한 회전 상태를 준비한 부분은 해당 API 구현 완료가 아니다.

## API 계약안

기본 `/api/v1`, JWT 필수, UTC ISO-8601, 목표·휴식은 ms, 오류는 기존 `{code,message,timestamp}`다.

| Method / 경로 | 요청 | 성공 |
| --- | --- | --- |
| POST `/routine-executions` | StartRequest + X-Execution-Key | 신규/동일 재시도 모두201, Location·Response |
| GET `/routine-executions/current` | 없음 | 200 `{execution:Response 또는 null}` |
| GET `/routine-executions?page=0&size=20` | page>=0, size=1~100 | 200 기존 페이지 형식, id DESC |
| GET `/routine-executions/{executionId}` | 없음 | 200 Response |
| POST `/routine-executions/{executionId}/authority-check` | X-Execution-Key, X-Execution-Authority-Version | 200 `{executionId,revision,authorityVersion,status}` |

현재/상세/이력은 JWT로 확인한 본인 데이터만 조회한다. 같은 계정의 다른 기기도 읽을 수 있으나 조회는 실행 권한을 발급하거나 이전하지 않는다. 미인증401·탈퇴403, 타인/없는 실행404 EXECUTION_NOT_FOUND다. 목록은 활성과 종료 이력을 모두 포함한다. 현재 없음은 조회 시점의 슬롯 부재이며 시작 요청이 이후 커밋할 수 있다.

### 시작 예시

```http
POST /api/v1/routine-executions
Authorization: Bearer <access-token>
X-Execution-Key: <앱에서 CSPRNG로 생성한 32바이트의 base64url 값>
Content-Type: application/json

{"startKey":"start-example-001","routineId":101,"routineRevision":0,"scope":"ROUTINE","selectedRoutineItemId":null}
```

startKey는 계정 범위 `[A-Za-z0-9._:-]{1,128}`다. routineId는 양수Long, routineRevision은 비음수Long이며 최신 원본 revision과 같아야 한다. scope는 ROUTINE 또는 ITEM이다. ROUTINE은 selectedRoutineItemId=null, ITEM은 현재 원본에 속한 항목 ID가 필수다. 잘못된 값은400 VALIDATION_ERROR, 원본 불일치409 ROUTINE_REVISION_CONFLICT, 없는/타인/삭제 원본404 ROUTINE_NOT_FOUND다.

ROUTINE은 전체 항목을 원래 순서대로, ITEM은 선택 항목 하나만 스냅샷에 넣는다. ITEM도 독립 executionId와 실행 이력·단일 슬롯을 사용한다. 한 계정의 전체 실행이 있으면 별도 ITEM 실행도409로 거부한다. 기존 `/exercise-records`만 쓰는 독립 운동의 슬롯 정책은 변경하지 않는다. 루틴에서 항목을 선택해 이 프로토콜로 시작하는 경우에만 해당 슬롯 정책을 적용한다.

201 응답 예시(합성 ID·시각·목표이며 제품 추천 콘텐츠가 아님):

```json
{
  "executionId":201,"revision":0,"status":"RUNNING","scope":"ITEM",
  "sourceRoutineId":101,"sourceRoutineRevision":0,
  "snapshot":{"schemaVersion":1,"name":"내 루틴","items":[
    {"executionItemId":"0937c0ac-2561-479c-a8d8-b99e54dcff99",
     "sourceRoutineItemId":"96fc18d3-d077-4933-a8c6-354741a66dd2",
     "sourcePosition":2,"position":1,"exerciseType":"SQUAT",
     "goal":{"setCount":2,"repetitionsPerSet":10,"holdDurationMsPerSet":null},"restAfterMs":60000}
  ]},
  "currentItemId":"0937c0ac-2561-479c-a8d8-b99e54dcff99",
  "progress":{"processedItems":0,"achievedItems":0,"totalItems":1},
  "nextAction":"START_ITEM","authorityVersion":1,
  "startedAt":"2026-11-10T01:00:00.123456Z","records":[]
}
```

위 예시는 ITEM 시작 요청으로 selectedRoutineItemId를 지정한 경우다. 반복 운동은 repetitionsPerSet만, PLANK는 holdDurationMsPerSet만 사용한다. 원본의 null/0·목표·휴식을 임의 변환하지 않는다. sourcePosition은 원본의 위치, position은 실행 내부의1부터 시작하는 순서다. 같은 종목도 항목별 새 executionItemId로 구분한다.

현재 홈 이어서 하기에는 실행 이름·스냅샷 목표·현재 항목·권한 버전·상태·nextAction을 사용한다. RUNNING은 루틴 실행 슬롯 할당 상태이며 측정을 자동 시작한 상태가 아니다. 다음 운동도 사용자가 직접 시작해야 한다. SUSPENDED의 nextAction은 REVIEW_AND_RESUME, 종료 상태는 NONE이다.

**진행 정보의 범위:** 이번에는 생성 초기의 processedItems=0/achievedItems=0과 스냅샷 totalItems만 제공한다. 항목·세트 명령이 아직 없으므로 기록 연결만 보고 완료/달성을 추정하지 않는다. 현재 항목도 첫 항목이다. 진행률·달성률 업데이트, 완료/건너뜀/부분 수행 상태와 실제 이동은 후속 작업이다. activeDurationMs·endedAt도 임의의0/null 완료값으로 만들지 않고 이번 응답에서 제공하지 않는다.

## 시작 재시도·트랜잭션·삭제

- 앱은 온라인 시작 요청 전에 startKey·동결 body·실행 키를 계정 범위에 보존한다. timeout/응답 유실 시 같은 값으로 재시도한다. 임의 새 startKey는 같은 논리 요청의 재시도가 아니다.
- 같은 계정·startKey·같은 body·원래 권한 키는 같은 executionId와 스냅샷을 반환한다. 응답은 현재 서버 상태일 수 있으며 이후 변경된 revision/status를 시작 시점 값으로 되돌리지 않는다. 원본 수정·삭제나 다른 활성 실행이 있어도 동일 시작 재시도는 원본·슬롯 검사보다 먼저 기존 실행을 찾는다.
- 같은 키·다른 body는409 EXECUTION_START_CONFLICT. 다른 시작 키·이미 점유된 슬롯은409 EXECUTION_ALREADY_ACTIVE. 잘못된 키는400, 유효한 형식의 다른 비밀키는403 EXECUTION_AUTHORITY_REQUIRED다.
- 사용자 행 PESSIMISTIC_WRITE를 기존 루틴 편집/삭제와 공유한다. 재시도 확인·슬롯 검사·원본 revision/소유권 확인·스냅샷·실행·슬롯 삽입이 한 트랜잭션이다. DB의 UNIQUE(owner_id,start_key), 슬롯 owner PK와 execution unique가 추가 방어다. flush 뒤 실패하면 실행/슬롯도 rollback한다.
- 슬롯은 RUNNING/SUSPENDED를 합쳐 계정당1개다. 기한·자동 만료가 없으며 SUSPENDED로 상태만 바뀌어도 유지한다. 후속 종료 명령은 최종 실적·종료 상태·슬롯 삭제를 같은 사용자 잠금/트랜잭션에서 처리해야 한다.
- ActiveExecutionDeletionGuard는 실제 슬롯을 조회해 같은 sourceRoutineId의 삭제를409 ROUTINE_HAS_ACTIVE_EXECUTION으로 거부한다. 시작이 먼저 커밋되면 삭제409, 삭제가 먼저 커밋되면 시작404다. 다른 루틴의 삭제는 허용한다.
- 원본 변경·항목 교체·논리 삭제는 독립 스냅샷과 기록 연결을 변경하지 않는다. 실행과 원본 사이에 삭제 cascade/FK를 만들지 않는다. 시작 키·스냅샷·권한/슬롯의 보존 기간을 임의로 만료시키지 않는다. 향후 물리 정리 정책도 멱등 키 재사용과 과거 이력 보존을 함께 검토해야 한다.

## 별도 실행 권한·버전

X-Execution-Key는 앱이 CSPRNG로 생성한 **32바이트 난수**다. padding 없는 canonical base64url 43자로 전송한다. 서버는 SHA-256 해시만 저장하고 DTO·조회·오류에 키/해시를 노출하지 않는다. key를 startKey·device ID·JWT로 대체하지 않는다. 클라이언트의 난수 품질은 서버가 증명할 수 없으므로 Android는 안전한 생성·계정별 비밀 보관을 구현해야 한다. 요청 헤더를 로깅하지 않도록 운영 프록시/APM 설정도 함께 검토한다.

authorityVersion은 처음1이며 execution revision과 다른 의미다. revision은 데이터 변경 충돌, authorityVersion은 실행 권한 세대다. authority-check는 JWT 소유권에 더해 키와 현재 세대를 확인하고, 틀린 세대는409 EXECUTION_AUTHORITY_STALE로 거부한다. 이 확인은 시점 조회이며 이후 쓰기에 대한 영구 허가가 아니다. 후속 모든 쓰기는 사용자 잠금 아래 키·authorityVersion·expectedRevision을 다시 검증해야 한다.

시작 재시도는 초기 세대1의 동일 키 증명을 요구한다. 후속 전환/강제 복구로 세대가 바뀌면 원래 시작 요청 재전송은 권한을 복원하지 않고409로 거부한다. 이때 소유자는 GET 상세로 상태를 확인할 수 있다. 새 키 발급·사용자 확인·정상 동기화 완료 증명·회전·강제 복구 자체의 endpoint는 **미구현**이다. 테스트에서 저장된 세대/해시를 바꿔 이전 키를 차단한 것은 기기 전환 API 검증이 아니다.

## 기존 개별 기록 연결

기존 POST body·X-Candidate-Id·201/조회 응답은 바꾸지 않는다. 실행별 Response의 records는 `{executionItemId,recordId}` 배열이다. 원본 항목이 아니라 실행 스냅샷 항목을 참조한다.

RoutineExecutionService.linkRecord는 **내부 트랜잭션 연계 서비스**이며 공개 HTTP endpoint가 아니다. 본인 실행·기록, RUNNING, 실제 스냅샷 item ID, 종목 일치, 별도 키·세대·expectedRevision을 검증한다. recordId PK로 한 기록을 여러 항목에 연결하지 못하게 하며 동일 연결 재시도는 동일 결과를 반환한다. 잘못된 소유자는404, 종목/항목은400, revision/다른 연결은409다. 기존 기록 내용을 재작성하지 않는다.

향후 항목 완료 명령은 기존 ExerciseRecordService.create와 linkRecord 및 항목 상태/슬롯 갱신을 한 외부 트랜잭션으로 묶어야 한다. linkRecord만으로 항목 완료·세트·진행률·달성률을 증가시키지 않는다. 현재 기존 Android의 POST가 자동으로 실행에 연결되는 것은 아니다. 세트 중간부터 복원하거나 RECORD_DISCARDED를 루틴 부분 실적 저장으로 취급하지 않는다. 정상 완료 Outcome도 서버 저장 성공과 구분한다.

## DB 매핑·후속 검증

| 테이블 | 구조 |
| --- | --- |
| routine_executions | Long IDENTITY PK, owner_id FK users, start_key varchar128, UNIQUE(owner_id,start_key), @Version revision, source_routine_id/revision 값, status, started_at Instant, current_item_id UUID, authority_version, key hash varchar64, record_link_count, start_payload/snapshot_payload LOB JSON |
| routine_execution_slots | owner_id PK/FK users, execution_id NOT NULL UNIQUE FK routine_executions. 활성/중단 통합 슬롯 |
| routine_execution_records | record_id PK/FK exercise_records, execution_id FK routine_executions, execution_item_id UUID. cascade 없음 |

스냅샷은 기존 기록의 JSON 저장 패턴과 공통 JPA를 재사용한다. 처음 만들 때만 설정하며 원본 항목 행을 참조하지 않는다. 새 JSON schemaVersion=1, 항목 최대100개이며 원본 입력 검증을 그대로 사용한다. snapshot JSON 내부 item ID와 연결 행의 일치는 서비스에서 검증하며 DB FK가 JSON 내부까지 검증한다고 주장하지 않는다. 슬롯 owner와 실행 owner 및 기록 owner의 일치도 서비스 경계에서 검증한다.

DB 담당자: 최종 DBMS/버전·migration 도구는 TBD 유지. 위3개 테이블·기존 users/records FK·인덱스 ix_execution_owner_id·LOB 타입·UTC 정밀도·startKey collation을 baseline/upgrade에 반영해야 한다. MySQL/PostgreSQL validate 프로필은 스키마 준비가 필요하다. PostgreSQL 기존 @Lob String의 large object 처리·삭제 정책, 실제 DB 잠금/격리·교착·제약·rollback·다중 서버·재시작 보존을 별도 검증한다. 계정 물리 삭제/백업·복구 때 실행·슬롯·키 해시·연결을 함께 보존/정리해야 한다.

## 실행·Android 인계

```bash
# backend/, Java21
env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew test --tests '*RoutineExecution*' --console=plain
env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew build --console=plain
```

dbMappingTest에 RoutineExecutionIntegrationTests를 추가했다. 기존 README의 격리된 폐기 가능 DB와 명시 동의 절차를 따른다. 이 작업은 create-drop이므로 공유/운영 DB에 실행하지 않는다.

```bash
DB_TEST_PROFILE=mysql DB_TEST_ALLOW_SCHEMA_CREATE=true bash ./gradlew dbMappingTest
DB_TEST_PROFILE=postgresql DB_TEST_ALLOW_SCHEMA_CREATE=true bash ./gradlew dbMappingTest
```

위 외부 명령은 실행 안내이며 이번 실제 접속 성공이 아니다. 파일 H2 검증은 같은 JVM의 별도 Spring context/EMF/풀을 종료·재생성해 파일을 다시 여는 검증이다. 프로세스/실DB 재시작과 구분하며 기본 H2 메모리 설정의 종료 후 보존을 보장하지 않는다.

Android는 새 API/DTO와 시작 키·비밀키의 계정별 보존, scope 선택, 홈 current 표시·온라인 authority-check를 연결해야 한다. 단독 항목도 활성 슬롯을 사용한다. GET 성공만으로 실행 권한을 주장하거나 다음 항목을 자동 시작하지 않는다. 앱 재실행·로그아웃 중단·로컬 미동기화 보관·WorkManager·다른 기기 전환은 별도 담당 범위이며 이번 서버 기반으로 완료됐다고 표시하지 않는다. 시작 실패/timeout에서 새 키로 자동 우회하지 않는다.

현재 Android ApiClient.kt의 ApiTransport는 JWT와 X-Candidate-Id만 전달한다. 신규 실행용 transport 또는 호환 가능한 확장으로 X-Execution-Key·X-Execution-Authority-Version을 별도로 지원해야 한다. candidateId나 requestId를 실행 비밀키로 재사용하지 않는다. 키 분실 시 JWT 로그인만으로 쓰기 권한을 복원하지 않으며 명시적 복구 API는 후속이다. 이 키는 별도 소유 증명이지 하드웨어 기기 증명은 아니므로 다른 기기에 복사하지 않고, 후속 전환에서는 세대 증가와 키 교체를 같은 트랜잭션으로 수행해야 한다.

## 요구사항 완료 경계

| 항목 | 상태 |
| --- | --- |
| 시작·중복 방지·스냅샷·현재/이력/상세·단독/전체 슬롯 | Backend 구현·H2 로컬 검증 완료 |
| R14 활성/재개 대기 통합 슬롯 | 영속 슬롯·DB 제약 구현. SUSPENDED는 준비 fixture로 유지 검증, suspend API 미구현 |
| R16 원본 수정과 스냅샷 격리 | 실제 실행 스냅샷 저장·독립 조회 구현 |
| R17 원본 삭제 후 이력·기록 보존 | 실제 내부 연결·조회 구현. 종료 상태·슬롯 해제는 fixture, 종료명령 E2E는 후속 |
| R18 활성 루틴 삭제 제한 | 실제 슬롯 provider로 시작/삭제 경합 및 중단 fixture 검사. 전체 종료 흐름까지의 삭제 정책 완료는 아님 |
| R01/R05 단독 실행·연결 기록 | 단독 실행 생성·내부 연결 기반. 항목 수행/종결 API·Android 연결은 후속 |
| R33 홈 현재 상태 | 초기 상태·스냅샷·nextAction 제공. 진행 체크포인트 이동·정확한 비율은 후속 |
| 실행 권한·버전 | 별도 해시·세대 확인 및 내부 쓰기 검증. P1 전환/복구 endpoint는 미구현 |
| 나머지 정책1~35·P0-3 잔여·P1·P2 | 범위 유지, 이번 작업으로 완료/축소/재분류하지 않음 |

기존 루틴 관리 문서·이전 보고서의 production guard 부재 설명은 해당 작업 당시 이력이다. 이번 실제 슬롯 provider 및 기존 재개방 테스트의 기대값을 변경한 이유는 위와 같다. 상세 결과·변경 파일·PR 초안은 [검증 보고서](routine-execution-verification.md)를 참조한다. 구현 단계에서는 Git 발행을 수행하지 않았으며 후속 사용자 요청에 따라 관련 파일만 커밋·일반 push한다. PR 생성·병합은 사용자가 직접 수행한다.
