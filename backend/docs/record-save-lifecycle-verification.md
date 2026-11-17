# 저장 수명주기 구현·검증 보고서

기능·API 예시·DB 스키마·Android 적용 절차는 [계약 검토안](record-save-lifecycle.md)을 따른다. 팀 FIXED 승인 전 공동 검토용 구현이다.

## 변경 파일·구현

| 파일(backend/ 기준) | 역할 |
| --- | --- |
| src/main/java/com/scare/backend/domain/exerciserecord/ExerciseRecordService.java | 기존 생성 경로에 종결 확인, 조회·종결을 동일 사용자 잠금/트랜잭션에 연결 |
| src/main/java/com/scare/backend/domain/exerciserecord/RecordSaveCandidateController.java | JWT 후보 조회 GET 및 discard POST |
| src/main/java/com/scare/backend/domain/exerciserecord/RecordSaveClosureEntity.java | 영속 최종 미저장 표식, owner/candidate unique, UTC closedAt |
| src/main/java/com/scare/backend/domain/exerciserecord/RecordSaveClosureRepository.java | 사용자 범위의 표식 조회 |
| src/main/java/com/scare/backend/domain/exerciserecord/dto/RecordSaveCandidateResponse.java | SAVED/OUTCOME_UNKNOWN/NOT_SAVED_CONFIRMED·recordId·closedAt |
| src/test/java/com/scare/backend/domain/exerciserecord/RecordSaveLifecycleIntegrationTests.java | 실제 Security/MVC/JPA/트랜잭션·경합·rollback·unique 검증 |
| src/test/java/com/scare/backend/domain/exerciserecord/RecordSaveLifecycleRestartTests.java | 임시 파일 H2를 닫고 별도 Spring context에서 재개방 |
| build.gradle.kts | 기존 외부 dbMappingTest 선택 대상에 lifecycle 통합 테스트 한 줄 추가. 의존성·기동 설정 변경 없음 |
| docs/record-save-lifecycle.md | 계약안·예시·재시도/종결·보존 정책·Android/DB 인계·요구사항 범위 |
| docs/record-save-lifecycle-verification.md | 이 보고서·실행 결과·PR 초안 |

종결 후 늦은 POST를 기존 생성 경로에서도 차단한다. 저장된 기록에 종결을 요청하면 SAVED와 기존 ID를 반환하며 삭제하지 않는다. UNKNOWN 조회는 표식을 만들지 않는다. 기존 기록이 있는 후보는 backfill 없이 SAVED로 처리한다. 같은 후보의 requestId 변경은 새 identity가 아니다.

## 검증

환경: WSL Linux JDK 21, 저장소 Gradle Wrapper, 일반 test의 강제 h2 프로필. Gradle 캐시 쓰기 및 테스트 JVM 실행은 샌드박스 밖 권한으로 수행했다. 최초 Wrapper 실행은 캐시 경로 읽기 전용으로 실패하여 권한을 요청한 뒤 재실행했다.

작업 디렉터리 backend/:

```bash
env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew test --tests '*RecordSaveLifecycle*' --console=plain
env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew build --console=plain
env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew build --rerun-tasks --console=plain
```

신규 기본 테스트 첫 실행은 테스트 헬퍼 `request()`와 MockMvc 정적 메서드 이름 충돌로 compileTestJava 실패했다. 헬퍼를 `savedRequest()`로 바꾼 뒤 대상 테스트 7개(통합 6 + 재개방 1)가 성공했다. 이후 잠금 대기·rollback과 실제 unique 위반 테스트 2개를 추가하여 전체 빌드에서 다시 검증했다.

커밋 직전 최종 전체 빌드(`--rerun-tasks`): **BUILD SUCCESSFUL**, exit 0, 2m6s, 7 actionable tasks 모두 executed. test는 실제 실행됐으며 전체 XML 집계 **22 suites / 184 tests / failures 0 / errors 0 / skipped 0**이다. 신규 통합 8개와 재개방 1개가 포함된다. 이후 변경은 문서뿐이며 실행 코드·테스트 변경은 없다. 앞선 전체 빌드도 1m59s에 성공했다.

신규 suite timestamp: 통합 `2026-11-09T17:28:23.236Z`, 재개방 `2026-11-09T17:28:23.905Z`(KST 2026-11-10). 보고서 `build/reports/tests/test/index.html`, XML `build/test-results/test/`. JAR 생성·전체 회귀 검증 완료. 기존 DTO 테스트의 deprecated API 안내와 JVM CDS 안내가 있었으며 테스트 실패는 없다. `git diff --check` 통과.

| 시나리오 | 검증 방식·한계 |
| --- | --- |
| 응답 유실 후 재시도 | 첫 HTTP 결과를 무시한 뒤 후보 조회·같은 POST로 같은 ID 확인. 실제 네트워크 패킷 유실 주입 아님 |
| 부재·UNKNOWN | 조회해도 표식 없음, 이후 POST 가능. 단순 부재가 최종 미저장이 아님 |
| 저장 대 종결 경합·중복 종결 | 6스레드 × 12후보, 매번 저장/종결이 동일 최종 결과를 보고 기록/표식 중 하나만 존재 |
| 이미 저장된 후보 종결 | 기존 ID의 SAVED, 종결 표식 없음 |
| 종결 후 늦은 저장 | 새 X-Request-Id, 동일/다른 body 모두 409 CANDIDATE_CLOSED, 기록 생성 없음 |
| 같은 키 다른 내용 | 저장된 키는 기존 IDEMPOTENCY_CONFLICT 유지 |
| 타인 후보·JWT·탈퇴 | principal namespace만 접근, 타인 기록은 보이지 않고 본인 종결이 타인 결과를 바꾸지 않음. 미인증/위조 401, 탈퇴 403 |
| 트랜잭션 실패 | 실제 flush 후 예외 rollback, 상태 UNKNOWN과 재시도 성공. 저장·종결 양쪽 검증 |
| 잠금 대기 중 첫 작업 rollback | 첫 트랜잭션이 잠금을 유지하는 동안 반대 요청 완료 안 됨, rollback 후 대기 요청이 결정. 양방향 검증 |
| DB unique 위반 | 같은 owner/candidate 표식 직접 중복 삽입 실패, 기존 최종 결과 불변 |
| 재개방 보존 | 같은 JVM에서 첫 Spring context/EMF/풀 종료 후 파일 H2를 새 context로 재개방. 저장·종결·시각·재시도·늦은 POST 차단 유지 |
| 기존 API 회귀 | 전체 build의 기존 Auth/User/Record/상세/통계/검증 테스트. 반복/PLANK null/0·기존 body·헤더 미지정·후보 충돌 포함 |

미실행: MySQL/PostgreSQL 실제 접속·잠금·migration·서버/DB 프로세스 재시작·다중 서버·실제 통신/DB 장애 주입·Android build/Emulator/Device E2E. 외부 테스트 대상 추가나 H2 성공을 실DB 성공으로 표현하지 않는다. 기본 H2 메모리 설정의 데이터는 서버 종료 후 보존되지 않는다.

## DB·공통 계약·다른 담당자 영향

- DB: `record_save_closures` 신규 테이블·FK·unique·시각 정밀도 migration 필요. 표식을 자동 만료시키지 않는다. MySQL/PostgreSQL 선정과 migration 도구는 TBD 유지. 사용자 잠금과 테이블 간 배타성을 실DB에서 확인해야 한다.
- 공통 계약: 신규 GET/POST·응답·409 코드 검토안 추가. 기존 공통 api-contract.md를 FIXED로 바꾸지 않았다. 기존 POST body와 성공 응답은 유지한다.
- Android: `retrySave()`의 같은 후보 재시도와 최종 종결은 양립하지 않으므로 상태 모델/호출부 수정이 필요하다. 일반 요청 거절과 영구 종결을 구분하고, UNKNOWN 상태에서 후보를 갈아 끼우지 않는다. 신규 조회/종결 Api·Repository 연결 및 계정/attempt 검사가 남아 있다. 이번 Android 변경 없음.
- Backend 내부 구현/로컬 검증과 제품 전체 완료를 구분한다. P0-2/P0-3 루틴 및 정책 1~35, P1 기기 전환, P2 기능의 범위를 축소하거나 완료로 표시하지 않는다.

## PR 초안

제목: `feat: 운동 기록 저장 결과 조회 및 미저장 종결 처리`

본문:

```markdown
## 변경 내용

저장 응답이 유실되면 기존 POST만으로는 최종 미저장을 확인할 수 없었습니다. 후보 결과 조회와 최종 미저장 종결을 추가하고 기존 POST도 영속 종결 표식을 확인하도록 연결합니다. 저장과 종결은 같은 사용자 DB 잠금 아래에서 처리합니다. 먼저 커밋된 결과를 유지하며, 이미 저장된 기록은 삭제하지 않습니다.

## 주요 파일

- ExerciseRecordService / RecordSaveCandidateController / RecordSaveCandidateResponse
- RecordSaveClosureEntity / RecordSaveClosureRepository
- RecordSaveLifecycleIntegrationTests / RecordSaveLifecycleRestartTests
- docs/record-save-lifecycle.md 및 검증 보고서

## 검증

- JDK21 `bash ./gradlew build --rerun-tasks --console=plain`: 성공, 22 suites / 184 tests, 실패·오류·스킵 0
- 응답 유실 모사, 6스레드 저장/종결 경합, 중복 종결, 늦은 저장, 소유권, rollback·잠금 대기·unique, 파일 H2 재개방
- 실DB 및 Android E2E 미실행

## 영향 범위

- 기존 POST/201/body 및 Auth/User/통계 유지, 종결 후보만 신규 409
- 신규 API는 공동 검토안이며 FIXED 승인 완료 아님
- 신규 record_save_closures 테이블 migration과 표식 보존 정책 필요
- Android의 요청 거절/최종 후보 종결 구분 및 신규 호출 연결 필요

## 남은 문제

MySQL/PostgreSQL 선정·migration·실DB 잠금/재시작 검증, Android 상태 모델/호출부 적용과 E2E, API 공동 계약 검토가 남아 있습니다.
```

## Git 상태

구현 완료 당시 브랜치 `feat/jaehui-record-save-lifecycle`, 기준 HEAD `6670444`, 관련 파일 10개(기존 2개 수정, 신규 8개)가 미커밋 상태였다. 기존 변경 삭제·reset/restore/stash 없음.

후속 사용자 요청에 따라 최종 코드 재검토·전체 테스트 재실행 후 이 10개 파일만 스테이징·커밋·일반 push한다. 커밋 메시지는 `feat: 운동 기록 저장 결과 조회 및 미저장 종결 처리`다. 저장소 밖 `D:\docs` 인수인계 파일, `.env`·실제 비밀값·빌드 산출물은 포함하지 않는다. PR 생성·병합은 사용자가 직접 수행한다. 커밋 해시와 push 결과는 Git 및 후속 완료 보고를 기준으로 확인한다.
