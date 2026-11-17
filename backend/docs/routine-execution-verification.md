# 루틴 실행 기반 구현·검증 보고서

범위: 사용자 제공 Master Prompt P0-3의 생성·조회·스냅샷·단일 활성 슬롯 기반. 신규 계약은 **PROPOSED / 공동 검토용 구현**이며 팀 FIXED 승인 완료가 아니다. [API·예시·DB·Android·완료 경계](routine-execution.md)를 함께 확인한다.

## 구현·변경 파일

아래 경로는 backend/ 기준이다. 신규15개·기존3개 수정, 총18개 파일이다.

| 파일 | 역할 |
| --- | --- |
| src/main/java/com/scare/backend/domain/routineexecution/RoutineExecutionController.java | POST 시작, GET current/history/detail, POST authority-check |
| src/main/java/com/scare/backend/domain/routineexecution/RoutineExecutionService.java | 소유권·멱등 시작·독립 스냅샷·슬롯·내부 기록 연결 트랜잭션 |
| src/main/java/com/scare/backend/domain/routineexecution/RoutineExecutionEntity.java | 실행·초기 상태·시작 키/body·JSON 스냅샷·권한 해시/세대·revision |
| src/main/java/com/scare/backend/domain/routineexecution/RoutineExecutionRepository.java | 계정별 시작 키/실행 상세/이력 조회 |
| src/main/java/com/scare/backend/domain/routineexecution/ExecutionSlotEntity.java | 계정당1개 PK 슬롯·실행 FK |
| src/main/java/com/scare/backend/domain/routineexecution/ExecutionSlotRepository.java | 현재 슬롯·중복 생성 검사 |
| src/main/java/com/scare/backend/domain/routineexecution/ExecutionRecordLinkEntity.java | 실행 항목·기존 기록 연결, cascade 없음 |
| src/main/java/com/scare/backend/domain/routineexecution/ExecutionRecordLinkRepository.java | 실행별 record ID 조회 |
| src/main/java/com/scare/backend/domain/routineexecution/ExecutionAuthority.java | 별도32바이트 키 형식·해시·constant-time 비교·세대 확인 |
| src/main/java/com/scare/backend/domain/routineexecution/ActiveExecutionDeletionGuard.java | 기존 가드에 실제 활성/중단 슬롯 조회 연결 |
| src/main/java/com/scare/backend/domain/routineexecution/dto/RoutineExecutionDtos.java | 요청·scope·스냅샷·진행 초기값·조회·권한 확인 DTO |
| src/test/java/com/scare/backend/domain/routineexecution/RoutineExecutionIntegrationTests.java | 실제 MVC/Security/JPA·동시 요청·권한·보존·rollback·슬롯 제약 |
| src/test/java/com/scare/backend/domain/routineexecution/RoutineExecutionRestartTests.java | 파일 H2의 슬롯·스냅샷·권한·연결 기록 재개방 |
| src/main/java/com/scare/backend/domain/routine/RoutineDeletionGuard.java | 실제 production provider 추가에 맞게 기존 설명 갱신 |
| src/test/java/com/scare/backend/domain/routine/RoutineManagementRestartTests.java | 실제 provider 등록을 기대하도록 기존 smoke 검증 수정 |
| build.gradle.kts | 기존 dbMappingTest에 실행 통합 테스트 추가 |
| docs/routine-execution.md | API·요청/응답 예시·DB·Android·정책/미완료 구분 |
| docs/routine-execution-verification.md | 이 보고서·검증 결과·PR 초안 |

기존 Auth/User/ExerciseRecord API DTO·성공 응답·Security·Android 소스·의존성·기본 DB 설정은 변경하지 않았다. 주요 제품 정책은 별도 활성 슬롯·단독 실행 scope·별도 실행 키·계정 범위 시작 키로 구현했다. 저장 결과 미확정 시 새 시작 키를 발급해 중복 실행을 우회하지 않는다.

## 검증 명령·결과

환경: WSL/Linux JDK21, 저장소 Gradle Wrapper, 일반 test의 강제 h2 프로필. Gradle 캐시·테스트 JVM 실행 권한을 사용한다.

```bash
env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew compileJava --console=plain
env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew test --tests '*RoutineExecution*' --console=plain
env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew build --console=plain
env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew build --rerun-tasks --console=plain
```

초기 컴파일 성공. 첫 통합 실행은13개 중12개가 실패했다. 원인은 연결 Entity의 편의 getter executionId가 JPA 영속 속성으로 해석되어 기록 연결 조회가 실패하고 시작 응답도500이 된 것이었다. Repository 파생 경로를 `execution.id`로 명시하는 `findByExecution_IdOrderByRecordIdAsc`로 수정했다. 이후 슬롯 DB 제약·재개방 검증을 포함한 **실행 대상15개(통합14+재개방1) 전부 통과**, BUILD SUCCESSFUL/exit0, 1m33s였다. 테스트 예외를 무시하거나 성공으로 바꾸지 않았다.

커밋 직전 최종 전체 빌드(`--rerun-tasks`): **BUILD SUCCESSFUL**, exit0, 3m19s. 7 actionable tasks 모두 executed이며 test는 실제 실행했다. 전체 XML 집계 **26 suites / 212 tests / failures0 / errors0 / skipped0**. 신규 실행 통합14개·재개방1개를 포함하며 기존 Auth/User/ExerciseRecord·루틴 관리 회귀 및 JAR 생성도 통과했다. 이후 변경은 문서뿐이며 실행 코드·테스트 변경은 없다. 앞선 전체 빌드도3m2s에 성공했다.

통합 suite timestamp `2026-11-09T18:26:11.610Z`, 재개방 `2026-11-09T18:26:12.380Z`(KST 2026-11-10). XML은 build/test-results/test/, HTML은 build/reports/tests/test/index.html이다. 기존 DTO 테스트의 deprecated API 안내·JVM CDS 안내와 의도적 슬롯 중복 삽입의 SQLState23505 로그가 있었으며 실패는 없다. git diff --check·신규 파일 공백·문서 링크 검증도 통과했다.

| 요청 검증 | 실제 수행·한계 |
| --- | --- |
| 동일 시작 재시도·응답 유실 | 첫 HTTP 응답 무시 후 재시도,4스레드 동일 시작이 하나의 실행/슬롯으로 수렴. 실제 패킷 유실 주입 아님 |
| 서로 다른 시작 경합 | 같은 계정의 서로 다른 키 동시 요청에201/409. 슬롯 유지·이력 중복 없음 |
| 키 재사용·다른 body/비밀키 | 다른 body409, 다른 credential403, 실행 내용 불변 |
| 중단 슬롯 유지 | DB에 SUSPENDED를 준비한 fixture에서 current/슬롯 유지·다른 시작/삭제 차단. suspend API 검증 아님 |
| 스냅샷 불변 | 실제 루틴 수정으로 이름·종목·목표·항목 교체 후 실행 JSON/이력·원래 시작 재시도 불변 |
| 단독 실행 | 반복 배치된 두 번째 항목만 선택, sourcePosition=2/position=1, 새 실행 항목 ID·목표·슬롯 유지 |
| 타인 접근·JWT | 본인 namespace만 조회, 타인 상세/권한 확인/원본 시작404, 미인증401·탈퇴403 |
| 입력·최신 원본 | 잘못된 scope/선택·키 형식·revision·목록 범위 거부, 실패한 시작에 슬롯/실행 없음 |
| 삭제 대 시작 경합 | 실제 두 HTTP 요청의201/409 또는404/204. 같은 사용자 DB 잠금으로 일관된 결과 |
| 루틴 삭제 후 실행·기록 보존 | 실제 서비스로 기존 ExerciseRecord 저장·내부 연결. 종료/슬롯 해제 fixture 후 원본 논리 삭제, 실행 스냅샷·연결·원래 recordId 조회 유지. 종료명령 E2E 아님 |
| 권한/버전 | 별도 키 필요·틀린 세대 거부. hash/version 회전 fixture 후 이전 키·원래 시작 재시도·내부 쓰기 차단. 실제 기기 전환 API 아님 |
| 트랜잭션 실패 | 실제 flush 후 rollback으로 실행/슬롯 및 기록 연결/version 복원, 같은 시작 키 재시도 가능 |
| DB 슬롯 제약 | 동일 owner 슬롯 SQL 중복 삽입이 실패하고 기존 current 불변. H2 제약 검증이며 실DB 아님 |
| 내부 기록 연결 | 타인 기록·잘못된 항목/종목·오래된 revision 거부, 동일 연결 재시도 멱등 |
| 파일 H2 재개방 | 같은 JVM에서 세 개의 독립 Spring context/EMF/풀을 차례로 종료·재생성. 중단 슬롯/권한/스냅샷/기록 유지, 종료 fixture·삭제 후 재개방해 과거 이력/기록 유지 |
| 기존 회귀 | 전체 build에 기존 Auth/User/ExerciseRecord 상세/통계/저장 수명주기·루틴 CRUD 포함 |

미실행: MySQL/PostgreSQL 실제 접속·migration·잠금/격리·다중 서버·실제 서버/DB 프로세스 재시작, Android 빌드·Emulator/Device E2E, 실제 네트워크/DB 장애 주입. 파일 H2 재개방 검증을 기본 H2 메모리 설정의 종료 후 보존 또는 운영 DB 보장으로 바꾸지 않는다.

## DB·Android·요구사항 상태

- DB 신규3개 테이블: routine_executions/routine_execution_slots/routine_execution_records. 기존 사용자·기록 FK, 시작 키 unique·슬롯 PK/unique·LOB·인덱스·revision·UTC 시각을 migration에 반영해야 한다. DBMS·migration 도구는 DB 담당자 제안 후 팀 결정이다. 자동 update를 운영 migration으로 쓰지 않는다.
- 시작/조회/스냅샷/단독·전체 슬롯/실제 삭제 가드/내부 연결 기반은 구현한다. R14·R16·R17·R18 관련 이번 사례를 검증하지만 전체 P0-3 상태 전이·종결 정책 완료는 아니다.
- 홈 현재 조회는 초기 진행과 nextAction을 제공한다. 항목 상태·완료 세트·실적·진행률/달성률·current 이동·활동 시간 계산은 아직 없으며 기록 링크에서 추정하지 않는다.
- SUSPENDED·종료·권한 회전은 준비 fixture로 검증했다. 실제 suspend/resume/end API와 정상 기기 전환·동기화 확인·강제 복구는 후속이다. 현재 생성한 슬롯은 후속 종료 API 전까지 HTTP로 해제할 수 없다.
- 기존 운동 기록은 새 필드 없이 유지한다. linkRecord는 내부 서비스이며 현재 Android POST가 자동 연결되는 것은 아니다. 후속 항목 완료는 기록 생성/연결/실적/상태/슬롯을 같은 트랜잭션에서 처리해야 한다.
- Android에 startKey/body/비밀키의 계정별 보존·안전한 난수 생성·API/DTO·홈/온라인 권한 확인을 인계한다. 키나 JWT/device ID를 서로 대체하지 않으며 모든 후속 쓰기에서 세대/버전을 다시 검증한다. 로컬 큐·화면·분석·로그아웃 중단·WorkManager는 별도 담당 범위다.
- 정책1~35와 원본 P0/P1/P2를 축소/재분류하지 않는다. 신규 계약/DB 방식을 팀 FIXED 또는 운영 완료로 표시하지 않는다.

## PR 초안

제목: `feat: 루틴 실행 생성 및 스냅샷 활성 상태 관리 구현`

```markdown
## 변경 내용

- 계정 범위 시작 키로 실행 생성 재시도 중복 방지
- 전체/단독 항목의 구성·목표·순서·휴식을 독립 스냅샷으로 저장
- 현재 실행·이력·상세와 홈 초기 진행 상태 조회
- 활성/중단 통합 슬롯 및 루틴 삭제 가드 연결
- JWT와 별도 실행 키 해시·권한 버전 확인, 기존 기록 내부 연결 기반

## 검증

- Java21: bash ./gradlew build --rerun-tasks --console=plain 성공
- 26 suites / 212 tests, 실패·오류·스킵0 (신규 실행 검증15개)
- 동일/상이한 시작 경합·스냅샷 격리·권한·삭제/시작 경합·rollback·슬롯 제약
- 중단/종료/권한 회전은 테스트 준비 fixture로 구분
- 파일 H2 재개방 검증, 실DB·Android E2E 미실행

## 영향 및 남은 작업

- 기존 API 유지, 신규3개 테이블 migration 필요
- 신규 계약은 공동 검토안, FIXED 승인 완료 아님
- 항목/세트 체크포인트·실제 중단/재개/종료·시간/진행률·기기 전환·Android 연결은 후속
- 현재 생성 슬롯을 해제하는 HTTP 종료 API는 아직 없음
```

## Git 상태

구현 완료 당시 브랜치 `feat/jaehui-routine-execution`, 기준 HEAD `7819907`, 관련 파일 18개(신규15개·기존3개 수정)가 미커밋 상태였다. 다른 변경 삭제·reset/restore/stash 없음.

후속 사용자 요청에 따라 최종 코드 검토·전체 회귀 테스트 재실행 후 관련 18개 파일만 스테이징·커밋·일반 push한다. 커밋 메시지는 `feat: 루틴 실행 생성 및 스냅샷 활성 상태 관리 구현`이다. `.env`·실제 비밀값·빌드 산출물 및 저장소 밖 `D:\docs` 파일은 포함하지 않는다. PR 생성·병합은 사용자가 직접 수행한다. 최종 커밋 해시와 push 결과는 Git 및 후속 완료 보고를 기준으로 확인한다.
