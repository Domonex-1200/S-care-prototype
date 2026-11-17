# MySQL/PostgreSQL 연결 준비 구현·검증 보고서

검증일: 2026-11-09 (Asia/Seoul). 브랜치: `feat/jaehui-db-profiles`.

## 기준 및 범위

사용자가 이번 대화에 제공한 Master Prompt와 후속 DB 프로필 작업 지시를 기능 요구사항 기준으로 사용했다. 시작 시 작업 트리는 깨끗했고, HEAD·로컬 `origin/main`·`git ls-remote origin refs/heads/main`이 모두 `f6dec6e41cb2cfae311efaf4b2bfb53453b1bac5`였다. 선행 PR #47의 조사/설계 문서가 병합되어 있었다. 다른 작업에 대한 reset/restore/stash, 브랜치 전환 및 사용자 변경 덮어쓰기는 수행하지 않았다.

`docs/backend-implementation-plan.md`는 기록 확장·루틴을 P1, 기기 전환을 P2에 배치하지만 원본 Master는 기록 확장·루틴을 P0, 기기 전환을 P1로 둔다. 이번 작업은 **원본 우선순위를 유지**하며 원본 P1 중 DB 연결 준비만 구현했다. 참고 자료의 순서를 새 계약으로 승인하지 않았다. 정책 1~35 및 나머지 P0/P1/P2 기능은 이 변경의 완료 주장에 포함하지 않는다.

## 구현 및 변경 파일

모든 경로는 `backend/` 기준이다.

| 파일 | 변경 |
| --- | --- |
| `build.gradle.kts` | 기존 MySQL/H2 재사용, Boot 의존성 관리에 따른 PostgreSQL runtime driver 추가. 일반 test의 H2 고정, 격리 DB 전용 dbMappingTest 작업 추가 |
| `src/main/resources/application.properties` | 기본 프로필 h2, 공통 validate/SQL init never/콘솔 비활성/JDBC UTC, 외부 환경 기본 SQL 출력 비활성. 기존 JWT 기본값 동작에 맞게 주석 정정 |
| `src/main/resources/application-h2.properties` | 기존 메모리 DB/계정/H2 dialect/update/SQL 출력 분리 보존 |
| `src/main/resources/application-mysql.properties` | DB_URL/DB_USERNAME/DB_PASSWORD, MySQL driver/dialect, validate |
| `src/main/resources/application-postgresql.properties` | 같은 접속 환경변수, PostgreSQL driver/dialect, validate |
| `src/test/java/com/scare/backend/global/config/DatabaseProfileTests.java` | 기본 프로필·두 외부 프로필의 실제 ConfigData 로딩, driver class, 환경변수 치환, H2 설정 혼입 방지 및 필수 URL 누락 확인 |
| `src/test/java/com/scare/backend/global/config/DatabaseMappingTests.java` | 기존 4 Entity의 커밋 후 별도 트랜잭션 읽기: ID, nullable 필드, 큰 LOB JSON, 한글·이모지, UTC Instant |
| `.env.example` | 비밀값 없는 설정 예시 |
| `README.md` | 프로필별 DDL 정책, 실행·격리 DB 준비·테스트 명령, API 예시, Android/DB 인계 |
| `docs/db-profiles-verification.md` | 본 보고서와 PR 초안 |

Entity/Repository/Service/Controller/DTO/보안 로직과 DB schema 선언은 변경하지 않았다. DB별 도메인 복제나 Migration/Testcontainers 등 추가 라이브러리 도입은 없다. PostgreSQL driver 추가는 사용자의 이번 명시적 요청 범위다.

커밋 전 JwtTokenProvider와 설정을 다시 확인했다. JWT_SECRET 미설정 시 application.properties의 기존 고정 기본값이 사용되며, 해석된 값이 빈 문자열일 때만 JwtTokenProvider가 키를 생성한다. 기존의 “미설정 시 시작마다 생성” 주석은 이 동작과 달라 정정했고, 설정값과 인증 동작 자체는 변경하지 않았다.

## 실제 실행 결과

환경: WSL/Linux OpenJDK 21.0.12.1, Wrapper Gradle 9.7.1. 기존 `JAVA_HOME`이 유효하지 않은 Windows 경로를 가리켜 명령별 Linux JDK 경로를 지정했다. 홈 Gradle 캐시 잠금 파일의 sandbox 쓰기 제한은 승인된 실행으로 해결했다. 최초 `test`는 기존 결과가 UP-TO-DATE여서 새 검증 증거로 삼지 않았고, 변경 후 `clean`으로 실제 전체 실행했다.

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew clean test bootJar --no-daemon
```

- `BUILD SUCCESSFUL`, 7개 작업 실제 실행.
- JUnit XML 16개 suite, **114 tests / failures 0 / errors 0 / skipped 0**.
- 신규 테스트 5개(DatabaseProfileTests 4개, DatabaseMappingTests 1개), 기존 테스트 109개.
- Auth/User/JWT/Security/Validation/ExerciseRecord 회귀 포함. 기존 기록 API 통합 테스트 11개에는 동시 재시도·소유권·멱등 충돌·rollback·기존 DTO 호환성 등이 포함된다.
- 실행 jar `build/libs/backend-0.0.1-SNAPSHOT.jar` 생성. 포함 라이브러리: MySQL connector 9.7.0, PostgreSQL 42.7.13, H2 2.4.240, Hibernate 7.4.5.Final. 서버 버전 또는 최종 지원 버전을 뜻하지 않는다.
- 기존 DTO 테스트의 deprecated API 및 JVM class sharing 경고가 있었으나 실패는 없었다.
- `git diff --check` 통과.

보호 장치 부정 검증:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew dbMappingTest --no-daemon
# 의도한 종료 코드 1: DB_TEST_PROFILE must be mysql or postgresql.

DB_TEST_PROFILE=mysql JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew dbMappingTest --no-daemon
# 의도한 종료 코드 1: DB_TEST_ALLOW_SCHEMA_CREATE=true is required.
```

두 실행 모두 테스트 JVM/DB 연결 이전에 차단됐다. 이 결과는 DB 연결 실패 또는 테스트 assertion 실패로 집계하지 않는다.

| 검증 항목 | H2 | MySQL | PostgreSQL |
| --- | --- | --- | --- |
| 프로필 설정 로딩 | 통과(기본 선택 포함) | 통과 | 통과 |
| driver class 로딩 및 jar 포함 | 통과 | 통과 | 통과 |
| 실제 DB 연결/Entity 저장·조회 | 통과 | **미검증** | **미검증** |
| 큰 @Lob JSON / ID / 한글·이모지 / null·0 / UTC Instant | 통과 | **미검증** | **미검증** |
| 실제 DB에서 validate 기동 / 제약·잠금·동시성 | 해당 외부 검증 아님 | **미검증** | **미검증** |
| 서버·DB 재시작 후 보존 | 인메모리, 보존 안 됨 | **미검증** | **미검증** |

실제 외부 DB 미검증 사유: WSL에 mysqld/PostgreSQL 서버 및 mysql/psql 클라이언트가 없고, Docker CLI는 WSL 통합 비활성 안내를 반환했다. 사용 가능한 Docker socket/로컬 DB 설치 및 제공된 외부 접속 정보도 확인되지 않았다. H2의 DB 호환 모드나 테스트 대역을 실제 연결 검증으로 사용하지 않았다. Docker·두 외부 DB 검증 명령은 README에 제공했으며 아직 실행하지 않았다.

DB와 Emulator/Android Device 연결 확인은 수행하지 않았다. 이 결과로 영속성·Migration·다중 기기·운영 지원 완료를 주장하지 않는다.

## DB·Android·계약 영향과 남은 일

- **공통 API 계약 변경 없음.** 신규 API/DTO 없음. 기존 요청/응답 예시와 실행 방법은 [README](../README.md)에 있다.
- Android의 기존 ExerciseRecordApi/ExerciseRecordMapper wire 필드, candidate 헤더, null/0 및 UTC/ms 계약을 유지한다. 앱 코드 변경 없음. 실제 기기·HTTPS 통합은 별도 검증이다.
- H2 실행은 기존 동작을 보존한다. 외부 DB는 사전 준비된 스키마를 요구하며 자동 생성/변경하지 않는다. Migration 미구현 상태에서 빈 DB로 일반 bootRun이 성공할 것으로 기대하면 안 된다.
- 기존 @Lob 매핑은 유지했다. PostgreSQL OID/large object 및 MySQL 문자셋/collation/LOB 길이의 실제 검증과 스키마·LOB 수명 정책은 DB 담당자와 후속 확인한다. 감사 필드 LocalDateTime의 시간대 한계도 README에 명시했다.
- DB 담당자는 DBMS/서버 버전 선정안, 검토 스키마·migration 및 DDL 권한 정책을 제공해야 한다. Backend는 선정 환경에서 매핑/동시성/권한 회귀, validate 기동, 재시작 보존 및 실패 복구를 실행해야 한다.
- 임시 격리 DB만 준비되면 DBMS 최종 선정 전에도 두 매핑 테스트를 각각 실행할 수 있다. 접속 URL·계정·안전한 secret 주입 경로 또는 Docker WSL 통합이 필요하다. 자격 증명은 저장소에 남기지 않는다.

## PR 초안

제목: `feat: prepare MySQL and PostgreSQL database profiles`

본문:

> 공통 설정에 들어 있던 H2 접속 정보와 ddl-auto=update를 H2 전용 프로필로 옮기고, 환경변수 기반 MySQL/PostgreSQL 프로필을 추가합니다. 기본 H2 개발·테스트 흐름을 유지하며, 외부 DB에서는 스키마 자동 변경 없이 validate만 수행합니다.
>
> 기존 Entity와 API를 유지하고 PostgreSQL runtime driver, 프로필 로딩 테스트, 큰 LOB·한글·nullable 필드·ID·UTC 매핑 테스트 및 격리 DB용 dbMappingTest 작업을 추가했습니다. 실행 안내와 비밀값 없는 설정 예시를 제공합니다.
>
> 검증: clean test bootJar 성공, 114개 테스트 통과. 프로필 미지정 및 파괴적 스키마 생성 동의 누락 시 외부 테스트 차단 확인. 두 외부 드라이버/설정 로딩은 통과했으나 WSL Docker/DB 환경 부재로 MySQL/PostgreSQL 실제 연결·매핑은 미검증입니다. DBMS 선정, Migration, 재시작 보존 및 운영 지원은 후속 작업입니다.

## Git 상태

커밋 대상은 위 10개 파일이다(기존 파일 수정 2개, 새 파일 8개). 실제 .env·개인 접속 자격 증명·빌드 산출물 및 다른 작업 파일은 포함하지 않는다. 사용자의 후속 지시에 따라 명시적 경로로 스테이징 후 전체 staged diff를 검토하고 커밋·푸시한다. 최종 커밋 해시와 푸시 결과는 완료 응답 및 Git 이력에서 확인한다. PR 생성·병합은 사용자가 직접 진행한다. 후속 검증은 격리된 두 DB에서 README의 `dbMappingTest`를 실행하고 실제 결과를 추가하는 것이다.
