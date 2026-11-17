# 운동 기록 저장 재시도·최종 미저장 프로토콜

상태: **PROPOSED / 공동 검토용 구현**. 이번 대화에서 사용자가 제공한 Master Prompt의 P0-1 저장 수명주기 범위다. 사용자는 권장 경로·처리안으로 공동 검토 진행을 선택했다. Android·DB 팀의 FIXED 승인 완료를 뜻하지 않는다. 원본 정책 1~35와 P0/P1/P2를 변경하지 않는다.

## 기준·선행 변경

- 브랜치 `feat/jaehui-record-save-lifecycle`, 시작 작업 트리 clean.
- HEAD·origin/main·실제 `git ls-remote origin refs/heads/main` 모두 `6670444cab7c67e150178b3e541d31cbf20184d1`. 상세 저장 PR #49, 날짜·달력·월간 집계 PR #50 포함.
- 기존 기록 POST·목록·상세·통계, JWT·소유권·null/0·UTC/ms·sessionDetails를 재사용한다. Auth/User/Security·Android 소스·의존성은 수정하지 않는다.
- 과거 `docs/backend-api-proposal.md` D04의 `/exercise-record-save-candidates/.../close`, requestId/expectedVersion은 제안이었다. 이번 안은 아래 경로와 candidate 단위 종결이다. 종결은 단방향이며 사용자 DB 잠금으로 직렬화되므로 expectedVersion 없이 구현한다. requestId는 저장 identity가 아니다.
- 과거 구현 계획의 기록 P1/기기 전환 P2 분류보다 사용자 원본의 기록 P0-1/기기 전환 P1을 우선한다.

## 계약안과 선택 근거

| Method / `/api/v1` 이하 경로 | 요청 | 성공 |
| --- | --- | --- |
| GET `/exercise-records/save-candidates/{candidateId}` | JWT, 본문 없음 | 200 CandidateResponse |
| POST `/exercise-records/save-candidates/{candidateId}/discard` | JWT, 본문 없음 | 200 CandidateResponse |
| POST `/exercise-records` | 기존 body, 선택 X-Candidate-Id | 기존 201·Location·기록 응답 유지 |

CandidateResponse: `candidateId: String`, `status: SAVED | OUTCOME_UNKNOWN | NOT_SAVED_CONFIRMED`, `recordId: Long?`, `closedAt: UTC Instant?`. 필드는 모두 존재한다. SAVED만 recordId가 있고 NOT_SAVED_CONFIRMED만 closedAt이 있다. closedAt은 서버 종결 시각이며 마이크로초 정밀도로 기록한다. exercise record 본문은 기존 상세 GET으로 조회한다.

```http
GET /api/v1/exercise-records/save-candidates/candidate-example-001
Authorization: Bearer <access-token>
```

200 예시(합성 예시):

```json
{"candidateId":"candidate-example-001","status":"OUTCOME_UNKNOWN","recordId":null,"closedAt":null}
```

```http
POST /api/v1/exercise-records/save-candidates/candidate-example-001/discard
Authorization: Bearer <access-token>
```

200 예시:

```json
{"candidateId":"candidate-example-001","status":"NOT_SAVED_CONFIRMED","recordId":null,"closedAt":"2026-11-10T00:00:00.123456Z"}
```

이미 저장된 후보의 조회·종결은 삭제하지 않고 다음처럼 반환한다.

```json
{"candidateId":"candidate-example-001","status":"SAVED","recordId":101,"closedAt":null}
```

늦은 POST는 409, 기존 오류 body 형식이다.

```json
{"code":"EXERCISE_RECORD_CANDIDATE_CLOSED","message":"Candidate was finalized without saving.","timestamp":"2026-11-10T00:00:01Z"}
```

| 상황 | 결과·클라이언트 행동 |
| --- | --- |
| 후보 행·기록 없음 | GET 200 OUTCOME_UNKNOWN. 아직 전송 안 됨·전송 중·rollback을 구분하지 않는다. GET은 행을 만들지 않는다 |
| timeout·네트워크 실패·5xx·파싱 실패 | 결과 불명확. 서버가 커밋했을 수 있다. 같은 후보·불변 body 재시도 또는 조회 |
| 저장 성공 후 응답 유실 | GET SAVED와 기존 recordId 또는 동일 POST 재시도로 복구 |
| 종결 커밋 완료 | NOT_SAVED_CONFIRMED. 이후 해당 후보 POST는 내용·attempt에 관계없이 409 |
| 저장·종결 동시 도착 | 사용자 행 DB 잠금을 먼저 획득하고 커밋한 작업이 결과를 결정. 저장 선행이면 양쪽 SAVED, 종결 선행이면 종결 성공·저장 409 |
| 종결 응답 유실·중복 종결 | 동일 후보로 종결 재시도. 기존 closedAt 그대로 반환 |
| 저장된 후보에 종결 | 200 SAVED. 삭제·상쇄·철회하지 않는다 |
| 저장된 같은 키·다른 유효 body | 기존 409 EXERCISE_RECORD_IDEMPOTENCY_CONFLICT. 새 키로 자동 우회 금지 |
| 종결된 같은 키·다른 유효 body | 409 EXERCISE_RECORD_CANDIDATE_CLOSED. 종결은 특정 body만 막는 것이 아니다 |
| 잘못된 후보 | 기존 `[A-Za-z0-9._:-]{1,128}` 검사, 400 VALIDATION_ERROR |
| 타인과 같은 후보 문자열 | principal 사용자 namespace의 후보만 조회·종결. 타인의 존재·recordId 노출 및 변경 없음 |
| 미인증·탈퇴 | 기존 JWT/사용자 검사 재사용. 401/403, 종결 표식 생성 없음 |

GET은 조회 중 확인한 상태다. OUTCOME_UNKNOWN 응답 직후에도 동시 POST가 커밋할 수 있다. 부재·404·timeout·400·401·409 일반 오류를 최종 미저장으로 해석하지 않는다. 서버가 확인한 두 최종 상태만 단방향이다. 요청 수신이나 flush만으로 성공을 알리지 않으며 프록시 트랜잭션 커밋 뒤 Controller에 결과가 전달된다. 커밋 실패·잠금 실패 응답은 최종 결과 증거가 아니다.

## 식별 규칙·구버전 호환·Android 인계

1. candidateId는 **계정 내 하나의 동결된 저장 후보**다. requestId/attempt는 전송 추적용이며 바뀌어도 새 저장·종결 취소가 아니다. 후보 ID는 영구 재사용하지 않는다.
2. 응답 유실·불명확 상태에서는 같은 후보와 같은 body를 보존한다. 새로운 후보를 자동 발급하면 중복 저장될 수 있다.
3. 최종 미저장은 후보 자체를 닫는다. 종결 후 같은 후보로 새 attempt를 보내도 저장할 수 없다. 운동 복귀 후 새로 동결한 결과 등 명시적인 새 저장 의도에는 새로운 후보 UUID를 발급한다. 종결을 철회하는 API는 없다. 새로운 후보로 같은 결과를 의도적으로 다시 저장하는 정책/UI는 Android 공동 검토가 필요하며 자동 우회하지 않는다.
4. 현재 `WorkoutSessionController.retryUnknownSave()`는 같은 candidate/requestId로 재시도한다. `retrySave()`는 NOT_SAVED_CONFIRMED 이후 같은 candidate에 새 requestId를 붙인다. **새 후보 최종 종결 응답을 기존 NOT_SAVED_CONFIRMED 분기에 단순 연결하면 retrySave가 영구 409에 빠진다.** Android는 요청 단위 거절과 후보 최종 종결을 분리하고 종결 후 재시도 선택을 제거하거나 명시적 새 후보 수명주기를 구현해야 한다. 현재 원격 Repository의 `ConfirmedRejected`도 영구 종결과 같지 않다.
5. Android Api/Repository에 조회·종결 메서드와 DTO 파싱을 추가해야 한다. 조회 UNKNOWN이면 측정을 다시 시작하거나 RECORD_DISCARDED 확정으로 처리하지 않는다. 종결 응답 UNKNOWN은 정상 서버 결과가 아니며, 통신 오류는 UNKNOWN을 유지한다. 서버가 SAVED를 반환하면 recordId의 실제 기록을 조회·확인하고 기존 Outcome에 연결한다. 로컬 attempt와 계정이 여전히 일치하는지도 확인한다.
6. 기존 POST body/201 응답 및 X-Candidate-Id 동등성 규칙은 유지한다. 헤더 없는 구버전 요청은 서버 UUID를 매번 발급하므로 안전한 재시도·후보 조회·종결을 사용할 수 없다. 신규 기능을 사용하는 클라이언트만 명시적 후보 ID로 조회·종결을 호출하는 방식으로 적용한다. 새 전용 헤더나 feature version은 필요하지 않다는 권장안이다.
7. 이미 존재하는 운동 기록은 조회·종결 시 SAVED의 근거다. 별도 backfill 없이 종전 기록도 보호된다. 기록을 종결 표식으로 옮기거나 기존 JSON을 변경하지 않는다.
8. RECORD_DISCARDED는 운동 결과 저장 body로 보내지 않는다. 이 API는 기록 저장 요청과 분리된 후보 제어 명령이다. 루틴 중도 종료·부분 실적 저장은 루틴 계층의 후속 작업이며 이 종결로 대체하지 않는다.

권장안 대안은 attempt만 종결하거나 별도 API 버전을 만드는 것이다. attempt 종결은 다른 늦은 attempt의 저장을 막지 못하므로 이번 최종 미저장 요구를 충족하지 않는다. 별도 버전은 모든 구경로도 종결 표식을 확인해야 하므로 구현 중복 이점이 작다. 위 의미·경로·오류명을 Android·Backend·DB가 공동 검토한 뒤 공통 계약에 반영한다. 이번에 공통 `docs/api-contract.md`를 FIXED로 바꾸지 않는다.

## 트랜잭션·DB 작업 연결

기존 `ExerciseRecordService.create`와 `discard`가 동일한 users PK 행에 PESSIMISTIC_WRITE 잠금을 먼저 획득한다. 없는 후보도 사용자 행이 공통 잠금 지점이다. 종결 표식 조회·기록 조회·삽입을 같은 트랜잭션에서 수행한다. JVM 메모리 락·캐시에 의존하지 않는다. 사용자별 다른 후보도 직렬화되는 기존 비용은 유지한다. GET은 잠금을 잡지 않아 UNKNOWN이 일시적으로 보일 수 있으며, 종결은 그 상태를 믿지 않고 DB 잠금을 획득한 뒤 다시 확인한다.

추가 테이블 `record_save_closures`:

| 필드 | JPA 매핑·제약 |
| --- | --- |
| id | Long IDENTITY PK |
| owner_id | NOT NULL FK users(id), LAZY ManyToOne |
| candidate_id | NOT NULL varchar(128) |
| closed_at | NOT NULL Instant, UTC, 마이크로초 정밀도 |
| uk_closure_owner_candidate | UNIQUE(owner_id, candidate_id) |

행의 존재 자체가 NOT_SAVED_CONFIRMED다. SAVED는 기존 exercise_records가 유일한 근거이므로 별도 상태 복제·기록 FK는 필요 없다. 두 테이블에 같은 후보가 공존하지 않는 불변식은 공통 사용자 잠금 아래 서비스에서 보장한다. DB 직접 삽입·다른 쓰기 경로도 같은 잠금 순서를 지켜야 한다. 테이블 간 배타성이 DB UNIQUE 하나로 보장된다고 주장하지 않는다.

**보존:** TTL·정리 작업을 추가하지 않는다. 늦은 요청의 최대 도착 기간이 없으므로 표식을 삭제하면 최종 미저장 보장이 깨진다. 기존 기록도 같은 후보의 SAVED 근거로 보존한다. 논리 탈퇴는 기존 사용자 행을 보존하고 접근을 차단한다. 물리 계정 삭제·법적 보존 기간·향후 기록 삭제/압축 정책은 DB/팀 후속 결정이며, 후보 identity가 다시 열리지 않도록 처리해야 한다. 임의의 보존 기간을 확정하지 않는다.

DB 담당 후속 작업:

- DBMS/버전·migration 도구 선정 후 신규 테이블·FK·unique·시각 정밀도 baseline/upgrade migration 작성. 기존 기록 backfill 불필요. 외부 프로필은 validate이므로 테이블 준비 전 기동 실패가 정상이다.
- MySQL candidate collation은 기존 기록 테이블과 종결 테이블 모두 대소문자를 구분하게 검토한다. PostgreSQL·MySQL 실제 생성 타입·인덱스 길이·격리 수준·락 대기/timeout·unique 경합·rollback을 확인한다.
- 기존 기록과 표식을 함께 백업/복구한다. 부분 복구로 한쪽만 과거로 돌아가면 중복/늦은 저장 방지가 깨질 수 있다.
- 서버/DB 재시작 보존·다중 서버 동시 요청은 실제 선정 DB에서 확인한다. 로컬 H2 결과를 실DB 보장으로 승격하지 않는다.

외부 DB 테스트 선택 대상에 `RecordSaveLifecycleIntegrationTests`를 추가했다. `dbMappingTest`는 기존과 같이 **폐기 가능한 빈 DB**에 create-drop을 수행하므로 운영·공유 DB에 실행하지 않는다. 기존 README의 환경변수/명시적 동의 방식을 사용한다.

```bash
# backend/, 격리 MySQL 또는 PostgreSQL URL/계정 환경변수 준비 후
DB_TEST_PROFILE=mysql DB_TEST_ALLOW_SCHEMA_CREATE=true bash ./gradlew dbMappingTest
DB_TEST_PROFILE=postgresql DB_TEST_ALLOW_SCHEMA_CREATE=true bash ./gradlew dbMappingTest
```

위 작업은 연결 가능한 환경에서 별도 수행할 검증 명령이며 이번 실행 성공을 뜻하지 않는다. 기본 H2 인메모리 설정은 바꾸지 않는다.

## 실행·검증 계획 및 범위

```bash
env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew test --tests '*RecordSaveLifecycle*' --console=plain
env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew build --console=plain
```

- 통합 테스트: 응답 무시 후 조회·재시도, 조회 부재의 비종결성, 중복 종결, 저장 후 종결, 늦은 POST·같은 키 다른 내용, 기존 payload, JWT·계정 namespace·탈퇴·잘못된 키.
- 경합 테스트: 실제 Spring 트랜잭션·H2·6개 스레드가 12개 후보에 저장/종결을 경쟁. 모든 결과 일치 및 기록/표식 중 한쪽만 존재 확인. 기존 동시 저장 회귀도 실행.
- 실패 테스트: 실제 saveAndFlush 후 커밋 전 예외로 트랜잭션 rollback. 기록/표식 모두 없고 UNKNOWN, 같은 후보 재시도 가능 확인. 첫 쓰기 트랜잭션이 잠금을 유지한 채 rollback하면 대기 중인 반대 작업이 최종 결과를 결정하는 두 방향도 확인한다. DB unique 위반 후 기존 종결 표식이 그대로인지 검증한다. 네트워크 장애·운영 DB 장애 주입과 구분한다.
- 재시작: 같은 테스트 JVM에서 임시 파일 H2를 사용하는 첫 Spring ApplicationContext·EntityManagerFactory·커넥션 풀을 종료하고 별도 ApplicationContext로 DB 파일을 다시 열어 SAVED/종결/시각/늦은 POST 차단을 확인한다. 같은 EntityManager 재조회나 인메모리 캐시 검증과 구분한다. OS 프로세스 재시작·실DB 보존 검증은 후속이며 기본 H2 메모리 설정의 데이터 보존은 제공하지 않는다.
- Android 빌드·Emulator/Device E2E·운영 DB·다중 서버·실제 프록시 응답 유실은 별도 검증이다.

실제 실행 결과·최종 변경 파일·PR 초안은 [검증 보고서](record-save-lifecycle-verification.md)에 기록한다.

## 요구사항 상태·다음 단계

| 요구사항 | 구현 범위·남은 의존성 |
| --- | --- |
| P0-1 저장 재시도·최종 미저장·늦은 요청 | Backend 구현, 로컬 검증 결과 별도 보고. 공동 wire 계약 및 Android 적용·실DB 검증 남음 |
| P0-1 기본/상세/날짜/달력/월간 기록 | 선행 구현 유지, 전체 회귀 대상. 이번에 새 완료로 계산하지 않음 |
| P0-2/P0-3·정책 1~35 루틴 | 이번 작업에서 구현하지 않음. 기존 계획 유지, 축소·재분류 없음 |
| P1 영속 DB | 공통 JPA 매핑 및 외부 검증 경로 연결. DBMS/migration/운영 보존 미완료 |
| P1 기기 전환 | 미구현. 이 API는 실행 권한 버전·기기 fencing을 제공하지 않음 |
| P2 추가 기능 | 범위 유지, 이번 변경 없음 |

다음 단계는 Android 상태 모델/호출부 및 DB migration·보존 정책의 공동 검토, 선정 DB에서 같은 테스트와 재시작/다중 서버 검증, 클라이언트에서 응답 유실·종결 경합 E2E다. 커밋·푸시·PR 생성·병합은 별도 사용자 요청 시 수행한다.
