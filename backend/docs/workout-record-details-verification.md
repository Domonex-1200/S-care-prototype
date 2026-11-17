# 운동 기록 상세 저장·조회 검증 보고서

검증일: 2026-11-09 (Asia/Seoul). 브랜치: `feat/jaehui-workout-record-details`.
기준 HEAD: `3688b82` (원격 main의 DB 프로필 병합 커밋). 미커밋 작업이 없는 상태에서 시작했다.

## 구현 범위 및 변경 파일

사용자가 이번 대화에서 제공한 Master Prompt P0-1의 **운동 기록 상세**를 검토 구현했다. [계약안·요청/응답 예시·Android 인계](workout-record-details.md)는 PROPOSED이며 팀 공통 승인/FIXED 상태가 아니다. 정책 1~35와 원본 P0/P1/P2 범위를 축소·재분류하지 않는다.

모든 경로는 `backend/` 기준이다.

| 파일 | 구현 |
| --- | --- |
| `src/main/java/com/scare/backend/domain/exerciserecord/details/ExerciseSessionDetails.java` | schemaVersion/goal/sets/endReason, 불변 세트 목록과 wire enum |
| `src/main/java/com/scare/backend/domain/exerciserecord/details/SessionDetailsValidator.java` | 목표·실적·세트 순서·합계·종료 사유·overflow 순수 검증 |
| `src/main/java/com/scare/backend/domain/exerciserecord/dto/ExerciseRecordCreateRequest.java` | 선택 sessionDetails와 교차 검증, 기존 8인자 생성자 및 상세 없는 기존 JSON 형태 보존 |
| `src/main/java/com/scare/backend/domain/exerciserecord/dto/ExerciseRecordResponse.java` | 수집된 상세만 추가 응답, 미수집이면 필드 생략 |
| `src/main/java/com/scare/backend/domain/exerciserecord/ExerciseRecordService.java` | 상세 조회 전달, 비 HTTP 호출의 상세 검증, 기존 직렬화/멱등/잠금/트랜잭션 재사용 |
| `src/test/java/com/scare/backend/domain/exerciserecord/ExerciseSessionDetailsValidationTests.java` | 31개 경계·미수집·null/0·enum·overflow·불변성 검증 |
| `src/test/java/com/scare/backend/domain/exerciserecord/ExerciseRecordIntegrationTests.java` | 기존 11개 유지 + 상세/과거 JSON/동시성/롤백/권한 8개 추가 |
| `docs/workout-record-details.md` | 계약 검토안, 전체 요청·응답 예시, 후보 업그레이드와 Android 안내 |
| `docs/workout-record-details-verification.md` | 본 보고서, 요구사항 상태 및 PR 초안 |

Auth/User/Security/Entity/Repository/Gradle/의존성/DB 프로필/Android 소스는 변경하지 않았다. 새로운 endpoint는 없고 기존 POST/GET/목록에 선택 구조만 추가했다. 공유 API 문서의 승인 상태를 변경하지 않았다.

## 실행 명령과 결과

환경은 기존 Java 21/Gradle Wrapper/H2다. Windows 경로로 남아 있는 JAVA_HOME 대신 명령별 Linux JDK 경로를 지정했다. 실제 외부 DB에 create/drop/update를 실행하지 않았다.

1차 대상 테스트:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew test \
  --tests '*ExerciseSessionDetailsValidationTests' --tests '*ExerciseRecord*Tests' --no-daemon
```

실제 74개 실행 중 1개 실패. 새 과거 payload fixture가 생성 직후 나노초 Instant와 H2 저장 후 마이크로초 Instant를 비교했기 때문이다. 원래 저장값의 불변성을 검증하도록 **재시도 전 DB 재조회 시각과 재시도 후 DB 시각**을 비교하게 고쳤다. 인증/실적/시각 계약이나 DB 정밀도를 변경하지 않았다. 같은 수정에서 Plank 정상 완료 상세 fixture도 추가했다.

최종 전체 실행:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew clean test bootJar --no-daemon
```

- exit 0, **BUILD SUCCESSFUL**, 7개 작업 실제 실행.
- JUnit XML 실제 집계: **17 suites / 153 tests / failures 0 / errors 0 / skipped 0**.
- 기존 기준 114개 + 이번 신규 39개(순수 검증 31개, 통합 8개).
- Auth/User/JWT/Security/기본 DTO/기존 DB 프로필/Entity 매핑 회귀 포함.
- `build/libs/backend-0.0.1-SNAPSHOT.jar` 생성. 빌드 산출물은 Git 변경에 포함하지 않는다.
- 기존 DTO 테스트의 deprecated API 경고 및 JVM class sharing 경고는 남아 있으며 테스트 실패는 없다.
- `git diff --check` 통과. 이 검증 뒤 애플리케이션/테스트 코드를 변경하지 않았다.

실제 결과: `build/test-results/test/TEST-*.xml`, `build/reports/tests/test/index.html`.

## 요구사항별 증거와 상태

아래 “완료”는 이 브랜치의 서버 검토 구현/H2 검증 범위다. 공동 계약 승인·Android 앱 연동·운영 DB 검증을 뜻하지 않는다.

| 요구사항 | 상태 | 증거 / 남은 의존성 |
| --- | --- | --- |
| Android Session/Outcome/Mapper 비교 | 완료 | 계약안의 실제 소스 비교표. 반복 목표/완료/현재 실적, Plank 정상 완료 전용 Outcome 및 Mapper의 정보 축소 확인 |
| 세트 목표·완료 세트·진행 세트 부분 실적·종료 사유 | 서버 구현 완료, 공동 계약 미확정 | 선택 상세 구조 및 검증. PARTIAL은 최종 저장 시점의 미완료 세트 실적이며 루틴 진행 상태와 별개 |
| 구버전 요청·과거 payload 조회 | 완료 | literal 과거 JSON을 직접 저장하고 조회/재시도. 상세 필드 부재 유지 및 원본 JSON·recordId·createdAt 불변 확인 |
| 신규 상세 round-trip | 완료 | 반복 운동 3종·Plank 부분/완료, GET 상세와 목록, 같은 후보 재시도 검증 |
| 세트별 실적과 총합·부분/빈 실적 | 완료 | 합계 불일치·번호/목표/상태 모순 거부, 실제 PARTIAL/0, []/0, sets=null 미수집 구분 |
| 반복/PLANK null·0·밀리초 | 완료 | 잘못된 0/null 조합과 단위 불일치 거부, 30500ms=30000+500ms 및 0ms 보존 |
| 같은 후보 재시도·내용 충돌 | 완료 | legacy/null 동일, legacy→상세 보강 및 상세 제거/목표 변경 409. 자동 새 후보 발급/기록 덮어쓰기 없음 |
| 동시 저장·롤백 | H2 검증 완료 | 4개 요청의 같은 상세가 1행/같은 ID. 같은 후보의 구/신규 payload 동시 요청은 201 한 건과 409 한 건. 외부 트랜잭션 rollback 시 행 없음 |
| 비 HTTP 상세 검증 | 완료 | 직접 서비스 호출에서 invalid 상세 거부 및 미저장 확인 |
| 타인 조회·탈퇴·인증 오류 | 완료 | 상세 기록의 타인 404, 탈퇴 403, JWT 누락/잘못된 JWT 401 및 기존 권한 회귀 |
| 루틴에서 구조·저장 재사용 | 기반 완료, 루틴 연동 미완료 | 순수 검증·불변 상세·기존 transaction 서비스 재사용 가능. 실행/세트 명령·권한·skip 기록 생성 방지는 미래 루틴 계층 작업 |
| Android 상세 전송·표시 | 미완료 | 기존 앱은 기본 DTO만 전송/조회. Candidate/Outcome 매핑, Plank 부분 snapshot, UI/큐/기기 E2E 필요 |
| 외부 DB 연결·LOB/제약/잠금·보존 | 미검증 | 기존 WSL에 사용 가능한 격리 DB/Docker 연동 및 외부 자격 증명이 없음. H2를 실제 MySQL/PostgreSQL로 대체 표기하지 않음 |
| P0-1 날짜·달력·월간 집계 및 최종 미저장/late 요청 종결 | 미완료 / 이번 상세 범위 밖 | 원본 기능 요구사항으로 유지. 별도 날짜·집계·저장 종결 계약 및 구현 필요 |

## DB 변경·다른 담당자 영향

새 테이블/컬럼/DDL 변경과 migration은 없다. 기존 `@Lob String payload`에 선택 상세를 저장하고 과거 행을 보정하지 않는다. 서버 재시작 보존·외부 DB 이식성·JSON 기반 통계 성능은 이 결과로 검증되지 않는다. DB 담당자는 선택 DB에서 LOB 길이/타입/문자셋·제약·잠금·보존을 검증하고, 세트 정규화/집계 구조가 필요한지 별도 검토해야 한다.

기존 Android 호출은 상세 없이 계속 동작하며 서버에서 기본 JSON 형태를 유지했다. 실제 Android 자동 테스트/에뮬레이터/기기/HTTPS 연동은 실행하지 않았다. 앱은 새 필드를 아직 보내거나 표시하지 않으며 계약안의 Android 인계 절차가 필요하다. 공통 계약 변경안은 선택 sessionDetails이고 FIXED 승인이 아니다.

## PR 초안과 Git 상태

제목: `feat: 운동 기록 목표 및 세트별 상세 저장 확장`

본문:

> 기존 운동 기록 API가 합계만 보존하던 한계를 보완하기 위해 선택 sessionDetails(목표·완료/부분 세트·종료 사유)를 저장하고 상세/목록에서 반환합니다. 과거 payload와 구버전 요청은 상세 미수집 상태로 유지하며 기존 JSON 형태·candidate 멱등성·충돌·소유권을 보존합니다.
>
> 세트 실적 합계·순서·운동별 null/0·목표·종료 사유·overflow를 검증하고, 순수 검증 모델과 기존 transactional 저장을 향후 루틴 항목에서 재사용할 수 있게 했습니다. 필드·검증 규칙은 PROPOSED 검토 구현이며 공동 계약 승인 완료를 뜻하지 않습니다.
>
> 검증: clean test bootJar 성공, 153개 테스트 통과. 과거 JSON·신규 round-trip·중복/동시/충돌/롤백·권한 회귀 포함. Entity/DDL/의존성 및 Android 소스 변경 없음. MySQL/PostgreSQL 실제 연결과 Android 상세 전송·기기 E2E는 미검증이며 별도 인계가 필요합니다.

최초 구현 후 위 9개 파일을 미커밋으로 남겼으며, 사용자의 후속 요청에 따라 최종 전체 테스트를 재실행하고 해당 파일만 명시적으로 스테이징·검토한 뒤 커밋·푸시한다. 커밋 메시지는 `feat: 운동 기록 목표 및 세트별 상세 저장 확장`이며 최종 해시와 푸시 결과는 완료 응답 및 Git 이력에서 확인한다. 이미 커밋된 DB 프로필 작업, 저장소 외부 D:\docs 요약 파일, 실제 .env·비밀값·빌드 산출물은 이번 커밋에 포함하지 않는다. PR 생성·병합은 사용자가 직접 진행한다. 후속 단계는 공동 상세 계약 검토 → Android 동결 snapshot 매핑/표시 → 실제 앱/선정 DB 검증이다. 원본의 나머지 P0/P1/P2는 별도 검증 가능한 PR로 진행한다.
