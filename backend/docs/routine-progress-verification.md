# 루틴 진행 검증·변경 목록·PR 초안

요구사항·API 전체·요약 예시·DB 매핑·Android 연동은 [루틴 진행 안내](routine-progress.md)에 있다. 이번 작업은 사용자 제공 Master Prompt의 P0-3 실제 구현이다. 원본 정책1~35와 P0/P1/P2 범위를 유지한다.

## 변경 파일

| 파일 | 내용 |
| --- | --- |
| src/main/java/com/scare/backend/domain/routineexecution/RoutineExecutionController.java | 명령 endpoint |
| src/main/java/com/scare/backend/domain/routineexecution/RoutineExecutionService.java | 명령 멱등·상태 전이·시간·실적 검증·기록/진행/슬롯 트랜잭션 |
| src/main/java/com/scare/backend/domain/routineexecution/RoutineExecutionEntity.java | 진행 JSON·종료 시각 |
| src/main/java/com/scare/backend/domain/routineexecution/ExecutionCommandEntity.java | 영속 명령 요청·확정 receipt, 실행+명령 키 제약 |
| src/main/java/com/scare/backend/domain/routineexecution/ExecutionCommandRepository.java | 명령 조회 |
| src/main/java/com/scare/backend/domain/routineexecution/dto/RoutineExecutionDtos.java | 명령/응답·항목·시도·세트·시간 구간 DTO |
| src/test/java/com/scare/backend/domain/routineexecution/RoutineProgressIntegrationTests.java | 실제 서비스·HTTP·동시 요청·실패 주입 검증 |
| src/test/java/com/scare/backend/domain/routineexecution/RoutineProgressRestartTests.java | 실제 진행 명령으로 파일 H2 context 종료/재개방 |
| build.gradle.kts | 수동 격리 DB 검증 대상에 새 통합 테스트 추가, 의존성/버전 변경 없음 |
| README.md | 진행 문서 링크 |
| docs/routine-execution.md, docs/routine-management.md | 과거 미구현 설명과 최신 진행 문서 연결 |
| docs/routine-progress.md | 계약안·DB 변경·Android 인계·정책별 경계·실행 안내 |
| docs/routine-progress-verification.md | 실제 결과·PR 초안·Git 상태 |

기존 Auth/User/ExerciseRecord·Security 구성·Android 소스·기본 DB 설정은 수정하지 않았다. 신규 공통 명령 API와 실행 응답 확장은 **PROPOSED**다. 사용자의 구현/공동 검토 선택을 받았으며 팀 FIXED로 표시하지 않는다.

## 검증 범위

- 전체 완료·skip+부분 완료·중도 종료·시작 전 종료·0실적·반복/PLANK null·단위.
- checkpoint+최종 summary 이중 합산 방지, 확정 세트 누락/수정·부분 실적 감소·다음 세트 역순 거부.
- 동일 명령 동시 전송의 한 번 반영, 서로 다른 동시 명령의 revision 경합, 새 commandId의 같은 세트 중복 합산 방지.
- 응답 유실을 가정한 같은 body 재시도, 같은 키 다른 payload 충돌, 종결 이후 동일 receipt 재응답·신규 변경 거부.
- 정상 중단·온라인 재개·새 시도·이전 시도 목표 합산 방지, 중단 공백 제외, 잘못된 시간/구간/미래/초과·역행 거부.
- 강제 앱 종료의 마지막 서버 확정 checkpoint 기반 중단·시간 보존. 실제 OS 앱 종료/Android 큐 검증은 아님.
- 기록 candidate 종결로 기록 생성이 거부될 때 상태/시간/슬롯 보존.
- 이미 기록을 삽입한 뒤 receipt 저장 실패를 주입하여 기록/연결/진행/슬롯 전체 rollback, 같은 요청 재시도 성공.
- JWT 없음401, 타인404, 현재 세대 검사·이전 세대 replay/신규 쓰기 거부. 세대 회전은 fixture이며 기기 전환 endpoint 검증이 아님.
- 실제 suspend/end에 따른 원본 삭제 제한·슬롯 해제·과거 연결 기록 보존.
- 파일 H2에서 실제 SUSPEND receipt, 재개·새 시도·ABORT·원본 삭제 후 context를 다시 열어 이력/기록 조회. 같은 JVM의 별도 context/EMF/풀 재개방이며 OS/실DB 재시작이 아님.

## 실행 결과

최종 명령:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew build --offline --console=plain
```

**BUILD SUCCESSFUL (3m48s)**. JUnit XML 실제 집계: **28개 클래스 / 230개 테스트 / 실패0 / 오류0 / skipped0**. 새 RoutineProgressIntegrationTests 17개와 RoutineProgressRestartTests 1개가 모두 포함되어 통과했다. 기존 인증·사용자·기록·상세/통계·저장 수명주기·루틴 관리/실행 회귀도 포함한다. bootJar와 plain jar 생성 성공.

결과: `build/reports/tests/test/index.html`, `build/test-results/test/TEST-*.xml`, `build/libs/backend-0.0.1-SNAPSHOT.jar`. 이 경로는 생성 결과이며 Git 추적 대상이 아니다. `git diff --check` 통과. 수동 DB 필터를 추가한 최종 Gradle 설정은 `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew help --offline --console=plain`으로 로딩을 확인했다(BUILD SUCCESSFUL, 2s). 이 명령은 외부 DB 접속 검증이 아니다.

초기 표적 테스트는 통과했다. 이후 확장된 18개 테스트 실행에서 통합17개 통과·재개방1개 실패가 있었으며, 원인은 endedAt의 나노초 입력과 DB 마이크로초 저장 정밀도 차이였다. Entity 종료 시각을 기존 startedAt과 같은 마이크로초로 정규화하여 수정했다. 이 실패를 운영 DB 검증으로 해석하지 않는다.

샌드박스 안에서는 Gradle 배포 다운로드/캐시 접근 및 테스트 실행이 차단되어, 승인된 실행에서 기존 캐시와 `--offline`을 사용했다. 외부 의존성을 새로 추가하지 않았다.

## 커밋 전 최종 재검증

사용자의 커밋·푸시 요청에 따라 최종 소스 상태에서 아래 명령을 실행했다.

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew build --rerun-tasks --offline --console=plain
```

**BUILD SUCCESSFUL (4m1s)**, 7개 task 모두 실제 재실행. JUnit XML 집계는 **28개 클래스 / 230개 테스트 / 실패0 / 오류0 / 스킵0**이다. 새 진행 통합17개·파일 H2 재개방1개 및 기존 전체 회귀가 포함된다. 검토 중 새로 수정할 결함과 미해결 실패는 발견되지 않았다. 기존 테스트 소스의 deprecated API 컴파일 안내는 있었으며 빌드는 성공했다. 실제 Android/외부 DB 검증을 실행한 결과는 아니다.

## DB·운영·Android 검증 상태

| 항목 | 상태 |
| --- | --- |
| 공통 JPA·H2 메모리 상태 전이/제약/동시 요청/rollback | 통과 |
| 파일 H2 context 재개방 보존 | 통과 |
| MySQL/PostgreSQL 연결 준비 | 선행 프로필 유지, 수동 dbMappingTest 대상 확장 |
| MySQL/PostgreSQL 실제 접속·잠금·제약·LOB·재시작 보존 | 미실행. 접속 환경/자격 증명 없음 |
| 최종 DBMS/버전·migration 도구/스크립트 | DB 담당자 제안·팀 선정/검토 필요 |
| Android 실제 Outcome adapter·로그아웃·큐·재전송·UI | 인계 문서 작성, 앱 코드 변경·기기/에뮬레이터 검증 미실행 |
| 실제 권한 전환·강제 복구 | P1 후속, 현재 명령 권한 검증과 구분 |

기본 H2 인메모리는 프로세스 종료 후 보존되지 않는다. 운영 적용에는 선정 DB의 승인된 스키마/migration, 격리 DB 검증, Android 전용 루틴 adapter/내구 큐·UTC/단조시계 연결, 공동 계약 검토가 필요하다.

## PR 제목·본문 초안

제목: `feat: 루틴 항목·세트 진행과 중단·재개·종료 원자 저장 구현`

본문:

루틴 실행은 생성·조회만 가능했고 항목 진행이나 종료를 저장할 수 없었습니다. 명시적 항목 시작, 세트 체크포인트, 완료·부분 수행·건너뜀, 일시 중단·재개와 최종 종료를 지원하는 명령 API를 추가합니다. 다음 항목은 사용자 시작을 기다리고, 이전 시도의 실적은 보존하되 새 시도가 전체 목표를 달성해야 항목 완료로 인정합니다.

실행 권한·revision·상태/순서를 사용자 행 잠금 아래 검증하고, 개별 기록·실행 상태·슬롯·명령 receipt를 한 트랜잭션으로 저장합니다. 같은 명령 재시도는 최초 receipt를 반환하며, 중단 공백은 활성 구간 누적 시간에서 제외합니다. skip/부분 수행을 포함하면 부분 완료로 판정하고 기존 개별 기록 API는 유지합니다.

검증: Java21 `./gradlew build --offline --console=plain` 성공, 230개 테스트 통과(실패/오류/스킵0). 중복·역순·동시 요청, 응답 유실 재시도, 반복/PLANK 부분 실적, 기록/receipt 실패 rollback, 중단/재개/시간·집계·삭제 제한과 파일 H2 재개방을 검증합니다. API/DB/Android 인계는 docs/routine-progress.md에 있으며 새 계약은 공동 검토 상태입니다. 실제 MySQL/PostgreSQL 및 Android 기기 연동·기기 전환/강제 복구 API는 검증 완료에 포함하지 않습니다.

## Git 상태

브랜치 `feat/jaehui-routine-progress`, 기준 HEAD `55fb0da`. 사용자 작업 삭제/reset/restore/stash 없음. 구현 단계에서는 수정8개·신규6개, 총14개 파일을 미스테이징·미커밋 상태로 남겼다. 후속 사용자 요청에 따라 해당 관련 파일만 스테이징·검토하고 `feat: 루틴 진행 저장 및 중단 재개 종료 구현` 메시지로 커밋·일반 push한다. `.env`·실제 비밀값·빌드 산출물·저장소 밖의 외부 요약 파일은 포함하지 않는다. PR 생성·병합은 사용자가 직접 수행한다.
