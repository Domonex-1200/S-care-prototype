# 날짜 필터·달력·월간 요약 구현·검증 보고서

검증일: 2026-11-09 (Asia/Seoul). 브랜치: `feat/jaehui-workout-record-statistics`.
상태: **서버 검토 구현/H2 검증 완료**, 신규 공통 계약은 PROPOSED. 팀 승인·Android 연동·운영 DB 지원 완료를 뜻하지 않는다.

## 기준과 범위

사용자가 이번 대화에서 제공한 Master Prompt P0-1의 날짜 범위 필터·달력 조회·월 요약을 구현했다. 원본 정책 1~35 및 P0/P1/P2를 유지한다. 과거 계획 문서의 기록·루틴 P1/기기 전환 P2 재분류보다 원본 P0/P1을 우선했다.

시작 시 지정 기능 브랜치에 미커밋 변경이 없었고 HEAD는 상세 확장 `c7dcda1`이었다. 원격 main을 fetch해 PR #49 병합 `3c526c2`를 확인했으며 파일 트리 차이가 없어 fast-forward했다. reset/restore/stash·다른 작업 변경 덮어쓰기는 없었다.

계약 검토안은 [API·예시·Android 인계](workout-record-statistics.md), 쿼리·인덱스와 루틴 후속 게이트는 [DB 문서](workout-record-statistics-db.md)를 따른다. 기존 shared `docs/api-contract.md`의 미구현 설명이나 미결정 항목을 공동 승인된 FIXED로 자동 갱신하지 않았다.

## 변경 파일

경로는 backend/ 기준이다.

| 파일 | 변경 |
| --- | --- |
| `src/main/java/com/scare/backend/domain/exerciserecord/ExerciseRecordController.java` | 선택 날짜 필터, calendar/monthly-summary GET, 날짜/월/zone 오류 400 처리 |
| `src/main/java/com/scare/backend/domain/exerciserecord/ExerciseRecordRepository.java` | owner + UTC 반개구간 페이지 쿼리, startedAt 및 startedAt/payload 스트림 projection |
| `src/main/java/com/scare/backend/domain/exerciserecord/ExerciseRecordService.java` | 기존 기본 목록 보존, 날짜 필터 및 달력/월 요약, 동일 사용자 검증·읽기 트랜잭션 재사용 |
| `src/main/java/com/scare/backend/domain/exerciserecord/statistics/RecordDateRange.java` | inclusive 지역 날짜 → UTC 범위, strict 날짜/월/zone 입력, DST 지원 |
| `src/main/java/com/scare/backend/domain/exerciserecord/statistics/MonthlyRecordTotals.java` | 실제 기록 합계, 완료 세트 수집 범위와 null 구분, 수치 overflow 감지 |
| `src/main/java/com/scare/backend/domain/exerciserecord/dto/ExerciseRecordCalendar.java` | 월·시간대·날짜별 저장 기록 수 응답 |
| `src/main/java/com/scare/backend/domain/exerciserecord/dto/ExerciseRecordMonthlySummary.java` | 월·시간대·횟수/일수/종류/경과/실적/세트 수집 범위 응답 |
| `src/test/java/com/scare/backend/domain/exerciserecord/RecordDateRangeTests.java` | 날짜 형식/순서·윤년·DST·건너뛴 지역 날짜 11개 검증 |
| `src/test/java/com/scare/backend/domain/exerciserecord/MonthlyRecordTotalsTests.java` | 0/미수집 및 Long overflow 2개 검증 |
| `src/test/java/com/scare/backend/domain/exerciserecord/ExerciseRecordStatisticsIntegrationTests.java` | 날짜·집계·미수집·권한·페이지·동시 후보·overflow 9개 통합 검증 |
| `build.gradle.kts` | 새 통계 통합 테스트를 기존 격리 DB용 dbMappingTest의 선택 목록에 추가(의존성 변경 없음) |
| `docs/workout-record-statistics.md` | API 계약안·정의·전체 JSON 예시·Android 전환 안내 |
| `docs/workout-record-statistics-db.md` | 쿼리·인덱스 제안·실DB 검증 및 루틴 연결 중복 방지 테스트 게이트 |
| `docs/workout-record-statistics-verification.md` | 본 보고서·요구사항 상태·PR 초안 |

Auth/User/Security/기존 요청·응답 DTO/Entity/DB 설정/Android 소스는 변경하지 않았다. 날짜 필터 없는 목록 페이지·정렬·POST/상세·candidate 동작을 보존했다.

## 실제 실행 결과

환경: 기존 Linux Java 21/Gradle Wrapper/H2. 유효하지 않은 Windows JAVA_HOME 대신 명령별 Linux 경로를 지정했다. 외부 MySQL/PostgreSQL의 create/drop/update는 실행하지 않았다.

대상 테스트:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew test \
  --tests '*RecordDateRangeTests' --tests '*MonthlyRecordTotalsTests' \
  --tests '*ExerciseRecordStatisticsIntegrationTests' --no-daemon
```

exit 0 / BUILD SUCCESSFUL. 실제 XML **3 suites / 22 tests / failures 0 / errors 0 / skipped 0**.

최종 전체 검증:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew clean test bootJar --no-daemon
```

exit 0 / **BUILD SUCCESSFUL**, 7개 작업 실제 실행.
XML 실제 집계 **20 suites / 175 tests / failures 0 / errors 0 / skipped 0**.
기존 기준 153개와 신규 22개를 모두 실행했다. 이전 테스트 수를 고정 전제로 삼지 않고 실행된 XML에서 집계했다.

기존 Auth/User/JWT/Security/DTO/상세/후보 동시성·충돌·rollback/DB 프로필 회귀를 포함한다. 실행 jar `build/libs/backend-0.0.1-SNAPSHOT.jar` 생성. 기존 DTO deprecated API 및 JVM class sharing 경고는 있으나 실패는 없다. `git diff --check` 통과. 마지막 코드·테스트 변경 후 위 전체 검증을 수행했으며 이후 문서만 정리했다.

결과 파일: `build/test-results/test/TEST-*.xml`, `build/reports/tests/test/index.html`.

## 요구사항별 상태

“완료”는 이 브랜치의 서버 검토 구현과 H2 검증에 한한다.

| 항목 | 상태 / 증거 |
| --- | --- |
| 날짜 귀속/zone/양끝 포함 계약 | 검토 구현 완료, 공동 계약 미확정. startedAt + 명시 IANA zone, 내부 UTC 반개구간 |
| 기존 목록 페이지/정렬/기본 호출 | 완료. 기본 20개 페이지 형태, size=2 필터 페이지·동률 id DESC·마지막 이후 빈 페이지/전체 수 검증 |
| 자정·월말·윤년·시간대 경계 | 완료. 한국 2월 시작/윤일 마지막 마이크로초·3월 시작 배제, UTC와 다른 달력 날짜, endedAt이 다음 달이어도 startedAt 귀속 |
| 빈 기간·잘못된 범위·입력 | 완료. 빈 목록/달력/요약, 누락 필드·빈 zone·잘못된 월·역순·비윤년 2월29일·잘못된 페이지의 400 |
| DST | 완료. 뉴욕 23h/25h 날짜 경계와 가을 1:30 두 시각 모두 집계. Apia 건너뛴 날짜의 0h UTC 범위는 순수 검증 |
| 부분·0·과거 세트 미수집 | 완료. 부분/0실적 포함, legacy 및 goal만 수집한 sets=null은 unknown, []는 known 0. 혼합 요약에서 전체 완료 세트 null, 알려진 완료 수·수집 범위 검증 |
| 운동 수·일수·종류·시간·실적 | 완료. 저장 행/지역 날짜/distinct 타입, 실제 경과·반복 합·PLANK ms 합. 목표·UTC 시각 차이에서 실적을 만들지 않음 |
| 타인 격리·인증·탈퇴 | 완료. 세 endpoint 모두 사용자별 제한, JWT 누락/오류·삭제 사용자 401, 탈퇴 403 |
| 후보 재시도/충돌의 집계 중복 | 완료. barrier를 사용한 4개 동시 POST가 1개 집계 기여, 충돌 요청 뒤에도 원래 횟수/시간/실적 유지 |
| 합계 overflow | 완료. Long overflow 시 기존 500, 음수·잘린/부분 합계 반환 없음 |
| 루틴 연결 전후 중복 방지 | 현재 집계는 운동 테이블만 사용. 루틴 실행·연결은 미구현이므로 실제 연결 검증 미실행. DB 문서에 N+1/동일 운동 반복/skip/부분/재전송/join 증폭 테스트를 후속 게이트로 추적 |
| DB 쿼리·인덱스/성능 | 쿼리와 projection 구현, 복합 인덱스 요구사항 문서화 완료. 인덱스 생성·실제 DB 실행계획/부하 검증은 미실행 |
| Android 새 API 연동 | 미완료. 기존 앱은 모든 페이지의 로컬 집계를 계속 사용. 새 query·응답 매핑·수집 범위 UI·기기 테스트 필요 |
| MySQL/PostgreSQL·보존·migration | 미검증. 사용 가능한 격리 DB/Docker 연동/외부 접속 정보가 없어 H2만 실행. DBMS 선정과 영속 운영 지원은 별도 |

## DB·Android 및 공통 계약 영향

Entity/DDL/마이그레이션 변경은 없다. `(owner_id, started_at, id)` 복합 인덱스는 DB 담당자 검토·선정 DB에서 실행계획 확인 후 별도 migration으로 반영해야 하며 이번에 생성하지 않았다. JSON LOB 집계 읽기 비용과 JDBC buffering은 실제 DB에서 측정해야 한다. H2로 외부 DB의 이식성·잠금·보존을 보장하지 않는다.

Android는 같은 zoneProvider ID를 목록 필터·달력·요약에 전달하고, completedSetCount=null을 known 합계 0으로 대체하지 않아야 한다. 현재 새 API 호출이나 Android 빌드/기기/HTTPS 검증은 하지 않았다. 신규 endpoint/필드·포함 정책은 PROPOSED이며 shared API 계약이 FIXED로 승인된 것은 아니다. 상세 API·안내는 API 문서를 따른다.

P0-1 전체에서 최종 미저장/늦은 요청 종결은 이번에 구현하지 않았다. 원본 루틴·기기 전환·영속 DB 요구도 후속 기능으로 그대로 유지한다.

## PR 초안 및 Git 상태

제목: `feat: 운동 기록 날짜 조회 및 달력 월간 집계 추가`

본문:

> 기존 운동 기록 목록에 선택 날짜 필터를 추가하고 날짜별 달력 조회·월간 요약을 제공합니다. startedAt과 명시한 시간대의 지역 날짜로 같은 UTC 범위를 사용하며 기존 기본 목록·페이지·정렬을 유지합니다.
>
> 부분/0실적 저장 기록을 포함하고 실제 경과·반복·PLANK ms를 합산합니다. 완료 세트는 수집된 COMPLETED만 세며, 과거 미수집 기록이 섞이면 전체 완료 세트는 null과 수집 범위를 반환합니다. 신규 API·집계 의미는 PROPOSED 공동 검토안입니다.
>
> 검증: clean test bootJar 성공, 175개 테스트 통과. 자정·윤년·월말·DST·페이지·권한·동시 후보·미수집·overflow 및 기존 회귀 포함. Entity/DDL/의존성·Android 변경 없음. 인덱스는 제안만 문서화했으며 실제 외부 DB 성능·Android 연동·루틴 연결 중복 방지는 후속 검증입니다.

최초 구현 후 위 14개 파일을 미커밋으로 남겼으며, 사용자의 후속 요청에 따라 최종 전체 테스트를 재실행하고 해당 파일만 명시적으로 스테이징·검토한 뒤 커밋·푸시한다. 커밋 메시지는 `feat: 운동 기록 날짜 조회 및 달력 월간 집계 추가`이며 최종 해시와 푸시 결과는 완료 응답 및 Git 이력에서 확인한다. 이미 커밋된 DB 프로필·운동 상세 확장, 저장소 밖 D:\docs 요약 파일, 실제 .env·비밀값·빌드 산출물은 이번 커밋에 포함하지 않는다. PR 생성·병합은 사용자가 직접 진행한다. 다음 단계는 공통 계약 검토 → Android 새 API 매핑 → 선정 DB 인덱스/실행계획·루틴 연결 게이트 검증이다.
