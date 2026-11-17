# Workout Record 구현·검증 현황 — 최신 상태 2026-11-03

> 과거 작업/회의 기록: 아래 구현 범위·테스트 수·미결정 목록은 원문 작성/갱신 당시의 기록이다.
> 최신 코드 기준 상태와 미해소 항목은 [현재 구현 현황](current-implementation-status.md), 후속 순서는 [로드맵](development-roadmap.md)을 확인한다.
> 원문의 내용과 결과는 보존하며 현재 검증 결과로 재사용하지 않는다.

전체 상태는 **PARTIAL(부분 구현)**이다. 팀원 원본 `D:\md\scare_backend_agent_master_prompt_original.md` 2,351줄을 기준으로 정리했다. Calendar·Monthly Summary도 현재 요구사항에 포함하며, 기본 요약 기능의 완료와 원본 전체의 완료를 구분한다.

## 한눈에 보는 최신 상태

- **완료한 내용:** H2에서 기본 운동 요약 저장·목록·상세, 후보 ID 기반 중복 방지를 구현하고 검증했다.
- **남은 Backend 작업:** Calendar·날짜 필터·월간 요약, 세트·목표·종료사유 상세, 최종 미저장 보장, 재시작 후 기록 보존.
- **함께 확인할 내용:** 날짜·집계·확장 데이터와 저장 결과의 의미. 구체 항목은 아래 논의 표와 [미결정 사항](workout-record-pending-decisions.md)에 정리했다.
- **검증 범위:** 최신 결과는 109 tests, failures 0, errors 0, skipped 0이다. H2·MockMvc 검증이며 실제 MySQL·Android 앱·운영 HTTPS는 미검증이다.

용어: summary는 세션 요약, DTO는 요청·응답용 데이터 형식, identity는 같은 저장 건을 구분하는 식별자다. timezone은 시간대, registry는 코드 목록이다. H2는 현재 사용하는 메모리 DB이며, MockMvc는 서버의 HTTP 처리를 테스트하는 도구다.

## 요구사항 진행표


현재 브랜치 `feat/jaehui-workout-records`, HEAD `5402a668cdfcc0831f4f6123daa7ee5c4297802b`. 지정한 네 읽기 명령 확인: staged/tracked diff 없음; 기존 untracked Record 코드/테스트/보고서 보존. 브랜치/스테이징 작업 및 이번 재개에서 fetch 수행 없음. 이전 중단된 fetch의 성공 여부를 최신 원격 증거로 사용하지 않는다.

아래 표는 원본 요구사항과 현재 구현·검증 결과를 함께 보여준다. 원문 위치는 원본 MD의 줄 번호다. 각 완료 표시는 해당 행의 로컬 동작·검증 범위에 한한다.

| 요구사항과 원문 위치 | 관련 구현 파일 | 검증 근거 | 상태 | 남은 작업·함께 확인할 내용 |
|---|---|---|---|---|
| 기존 상태·문서·코드 확인/보존 (1절 L13, 2절 L63, 3절 L97, 70절 L2129, 75절 L2290) | AGENTS.md, docs/**, 전체 Record 코드 | 지정 4개 Git 읽기 명령; 현재 feat/jaehui-workout-records | 완료 | 기존 untracked 코드/테스트/보고서 보존. fetch 재실행 없음 |
| 4 운동 enum·기본 경로/UTC/ms/JWT (4절 L141, 42절 L1251, 43절 L1283) | ExerciseType, ExerciseRecordController, DTO | DTO/JSON/MVC/통합 테스트; 숫자 enum 회귀 보완 | 부분 구현 | 기본 경로/단위 구현; 공동 확장 계약은 아래 별도 |
| 분석은 Android, raw 영상/pose 금지, 현행 구조 (5절 L180, 6절 L232, 17절 L597, 30절 L925, 31절 L949, 34절 L1009, 64절 L1861, 65절 L1899, 73절 L2230) | domain/exerciserecord/** | 정적 검토: summary만 저장, 분석/영상 API 없음 | 완료 | 행동·경계 준수. 알고리즘 정확도 검증 의미 아님 |
| 기존 인증/회원가입/로그인/회전/로그아웃 유지 (7절 L262, 8절 L306, 9절 L340, 53절 L1536) | domain/auth/**, global/security/** | AuthIntegrationTests, JwtTokenProviderTests, SecurityConfigTests | 완료 | 로컬 기존 동작 검증 기준. 운영 이메일·Access 즉시 폐기는 제공하지 않음 |
| 실제 이메일·발급/실패 횟수 제한 부재 구분 (10절 L372) | AuthService.sendCode | 코드 확인: 개발 로그만; rate limit 없음 | 원문상 후속 작업 | 52절 운영 Email/Security 단계에서 다룸; 완료로 간주 안 함 |
| 프로필 전체 필드, PATCH null 유지 (11절 L391, 12절 L454) | UserController/Service/Entity, UserProfileResponse | UserIntegrationTests, UserEntityTests, PasswordPolicyTests | 완료 | OAuth enum 존재는 OAuth 구현 아님 |
| JWT 소유권과 사용자 상태 (13절 L468) | ExerciseRecordService.currentUser/detail/list | 타인 404/목록 분리/위조 body userId/탈퇴·삭제 사용자 테스트 | 완료 | 기존 확정 ownership 유지 |
| Android 통신 연결/Domain-Network 분리 (14절 L491, 15절 L527, 47절 L1389, 67절 L1999, 69절 L2099) | Android Outcome/Candidate(읽기 전용), Backend DTO | 정적 대조; Android API Adapter 미확인/미구현 | 부분 구현 | Backend endpoint 검증과 앱 통합 별도. Android의 DTO/토큰/Adapter 연결 필요 |
| 반복 운동 총계·Plank null/0 의미 (16절 L565, 18절 L627, 44절 L1299, 45절 L1333) | CreateRequest, Response | DTO 단위 + 실제 POST invalid 조합/Plank 테스트 | 완료 | Backend가 횟수 재계산하지 않음 |
| 부분 저장/목표 완료/폐기 구분 (19절 L643, 20절 L686, 21절 L704) | 기본 summary DTO만; Android Outcome | Outcome.toSummary는 폐기 null; 서버에는 reason 필드 없음 | 부분 구현 | 부분 summary 저장 가능하지만 종료 사유 보존/폐기 요청 거부는 미구현. API 확장 필요 |
| 후보·시도 identity/재시도/결과 불명확 (22절 L722, 23절 L750, 24절 L774, 25절 L790, 26절 L816, 27절 L850, 58절 L1679) | RecordController/Service/Entity | 동시4요청/재시도/다른 payload409/시도 헤더 변경 테스트 | 부분 구현 | X-Candidate-Id 없으면 중복 보장 없음; requestId 영속 상태·최종 미저장/late 요청 종결 미구현 |
| Plank hold 저장·세트 결과·부분 저장 금지 (28절 L878, 29절 L900, 32절 L971, 33절 L995) | CreateRequest/Response, Android PlankSessionOutcome | hold null 조합 및 생성 테스트; 세트 데이터는 미수신 | 부분 구현 | hold와 session duration 구현; 완료 세트/목표/정상 완료만 저장 확인은 확장 계약 필요 |
| Plank criteria/preset 저장 (35절 L1044) | 관련 Backend 필드 없음 | 원문 명시 TBD | 결정 필요 | criteria 저장 여부/수치 미확정; 서버가 임의 기준 생성하지 않음 |
| Calendar/월간 운동횟수·완료세트·운동종류·날짜 (36절 L1068, 37절 L1098, 51절 L1480) | Calendar/MonthlySummary 코드 없음 | 정적 조사: endpoint/query/DTO 없음 | 미구현 | 이전 제외 철회. timezone/날짜 경계·완료세트 데이터 계약 필요 |
| 상세 세트별 실적·목표·완료상태 (38절 L1134, 59절 L1733) | 기본 RecordResponse만 | 기본 상세 HTTP 테스트; 확장 저장/응답 없음 | 부분 구현 | 합계/시각/종류만 구현. sessionDetails 확장 공동 의미 결정 필요 |
| normal/abnormal/score/feedback registry (39절 L1178, 40절 L1213, 41절 L1239) | score/feedback 기본 필드, 계산 없음 | Android가 score null/feedback [] 생산; arbitrary 계산 없음 | 결정 필요 | UI에만 있는 값을 생성하지 않음. registry·최종 summary 생산/score 공식 필요 |
| monotonic duration과 UTC 구분 (46절 L1357) | CreateRequest/Entity/Response | 같은 UTC 시각·독립 duration 단위 테스트 | 완료 | durationMs를 UTC 차이로 대체하지 않음 |
| DTO/Entity/응답 분리 (48절 L1409) | Record DTOs, Entity, Service.response | HTTP 응답 필드 및 정적 검토 | 완료 | Entity 반환 안 함 |
| DB 저장/스키마 (49절 L1429, 50절 L1454) | RecordEntity/Repository, H2 | 생성/조회/unique/rollback 실제 H2 | 부분 구현 | 기존 위임 설계 유지. 메모리 종료 후 보존 없음; 실제 MySQL 미검증 |
| 개발 단계 전체 유지 (52절 L1506) | 본 진행표 | 1~6 기본 저장/조회 구현 일부; Calendar/상세 확장 미완료 | 부분 구현 | 7 Android 연결, 8 Weekly 계약, 9 DB 안정화, 10 이메일·운영 보안, 11 후속을 삭제하지 않음 |
| Auth 문서와 구현 차이 보존 (54절 L1564) | api-contract 9~11/38절, AuthService | Refresh/Logout 구현 있으나 문서는 TBD | 결정 필요 | 기존 구현 삭제/공동 FIXED 승격 안 함; 팀 문서 동기화 필요 |
| 공통 오류 응답/HTTP 의미 (55절 L1611) | GlobalExceptionHandler, RecordController/Service | 400/401/403/404/409 코드·timestamp 검증 | 완료 | 신규 record 오류는 Backend 위임 구현 상태, 팀 공통 승인으로 주장 안 함 |
| 비밀번호 평문0%/HTTPS100%/Secret 보호 (56절 L1637, 57절 L1659) | BCrypt, SecurityConfig, application.properties | 기존 BCrypt 테스트; 배포 HTTPS 미실행 | 부분 구현 | 기존 개발 JWT fallback key 존재. 운영 Secret 주입/HTTPS는 후속·미검증 |
| Calendar timezone·날짜·월 경계 (60절 L1769) | 미구현 | api-contract 25절 필터 TBD + 원문60절 | 결정 필요 | 명시적 IANA timezone/start 기준 추천; UTC 날짜를 지역 날짜로 가정하지 않음 |
| Weekly Analysis (61절 L1791) | 미구현 | 원문: 실제 저장 데이터 우선, 단위/부분저장/주 시작/ratio/coaching TBD | 원문상 후속 작업 | 데이터·통계 의미 합의 후 구현; 이전 제외를 근거로 삭제하지 않음 |
| Diet/Coach/Premium/AWS (62절 L1815, 63절 L1837) | 추가 코드 없음 | 원문 명시 별도 요청/통합 이후 | 원문상 후속 작업 | 신규 인프라 생성하지 않음 |
| 필수 Record 테스트 전 항목 (66절 L1951) | ExerciseRecord*Tests | 생성/인가/검증/중복/페이지/rollback 실행; 나머지 아래 | 부분 구현 | Date filtering/Monthly summary 미구현으로 테스트 없음; 운영 DB 미검증 |
| 공동 의미 변경 시 결정 보고 (68절 L2067, 72절 L2202) | 보고서 결정 목록 | 정확한 근거/선택지/영향/독립작업 기록 | 완료 | 질문 미응답은 승인으로 처리하지 않음 |
| 전체 목표 완료 보고 (71절 L2163, 74절 L2268) | 본 보고서/진행표 | 기본 API는 재사용; 전체 원본 진행은 PARTIAL | 부분 구현 | Calendar/세트·상태/확인 계약 남음. 전체 완료 아님 |

## Backend 구현·검증 및 남은 범위

- 기존 구현 재사용: authenticated summary 생성·목록·상세, candidate 헤더를 이용한 중복 방지. H2 Entity/Repository, DTO, 서비스 사용자 상태/소유권 검사.
- 이번 보완: JSON 숫자 운동 타입을 enum 순번으로 수락하던 실제 오류 수정. 문자열 운동명 외 입력이 VALIDATION_ERROR가 되도록 했다. API 경로/정상 문자열/null 의미 변경 없음.
- 이번 신규 실제 HTTP 테스트 6개: 숫자 enum 거부, invalid 요청 후 DB 무저장, 날짜/ID 정렬과 페이지 이동·빈 페이지, 사용자별 후보 identity와 forged userId, 탈퇴/삭제 사용자, requestId 헤더 변경 및 snapshot 불변·후보 헤더 경계.
- Backend 미구현: Calendar/날짜 필터/월간 요약, 세트별 실적·목표·완료 사유 저장/상세, requestId별 결과 상태/최종 미저장 보장, 서버 재시작 후 기록 보존. 이를 Android 작업으로 넘겨 완료 처리하지 않는다.
- Android 연결 작업: 토큰 저장·Auth Adapter, Candidate/Outcome→Network DTO, X-Candidate-Id 생성/보존·재시도, 응답→SaveResult/Records UI 매핑. Android는 읽기 전용이며 앱 E2E 미실행.
- 원문상 후속: Weekly 의미 계약/분석(61절), MySQL·migration 안정화 및 실제 이메일·운영 Security(52절), AWS(63절), 별도 Diet/Coach/Premium(62절). 기존 필수 Calendar와 달리 이 항목은 원문 자체의 단계 구분이다.

## 함께 확인할 내용 — 공통: Android·Backend·DB

| 결정과 정확한 근거 | 선택지·추천안 | API/Android 영향 | 확인 후 진행할 기능 | 독립 진행 작업 |
|---|---|---|---|---|
| 날짜 기준/timezone, 원본60절 L1769, api-contract25절 L1029(필터 TBD) | 명시 IANA timezone + startedAt 지역 날짜 추천; 대안 사용자 프로필 timezone/고정 서비스 timezone | Calendar 요청·날짜 매핑 신규 계약, UTC Instant 원본은 유지 | Calendar/날짜 필터/월 경계 | 기본 목록·페이지·권한·검증 |
| 완료세트/목표/종료사유, 원본37/38/59절 L1098/L1134/L1733, api-contract15/27절 L677/L1073에 세트 필드 없음 | 선택적 sessionDetails에 목표·세트 실적·종료사유 수신, 기존 값 없음은 null 추천; 대안 별도 version endpoint | Android Candidate/PlankOutcome→DTO 추가 매핑; 기존 body 계속 허용 | 세트 상세/완료상태/월 완료세트 수 | 기존 합계 저장/조회·null/0 보존 |
| 부분 저장 포함/운동 횟수 의미, 원본19/37/61절 L643/L1098/L1791 | Calendar workouts는 저장 record 수 추천, 세트 집계는 실제 수신 완료세트만; 대안 목표완료만 포함 | 집계 응답 의미·Records UI 동기화 | 월간 요약 및 향후 Weekly | 소유권·DB 무결성 |
| candidate/request/record identity, 원본26/58절 L816/L1679, decision-log1870줄 이후 | 기존 위임 Backend 설계(후보 헤더 unique) 재사용; 정상 완료/Plank identity 생성은 Android 확인 필요. 최종 미저장에는 attempt 종결 프로토콜 별도 필요 | 안전한 재시도는 같은 후보/payload 필수, header 미전송은 중복 가능 | 서버가 보장하는 최종 미저장·late 요청 차단 | 현재 후보 기반 동시성·새 시도 재시도 검증 |
| score/feedback/normal-abnormal, 원본39~41절 L1178/L1213/L1239, api-contract19/20절 | null score/빈 feedback 현 생산값 보존; registry와 분석 단위는 공동 확정 | Android 최종 summary 생산 및 registry 필요 | 점수/normal-abnormal 통계·coaching | 운동 횟수/hold 기본 summary 검증 |

기존에 위임된 Backend 내부 스키마·Long ID·페이지 설계는 유지한다. 위 표는 추가 데이터의 공동 의미를 함께 확인하기 위한 것이다. FIXED/PROVISIONAL/TBD 상태는 유지하며, Calendar와 sessionDetails 질문은 아직 답변 전이다.

## 실행 증거

작업 디렉터리 `/mnt/d/workspace/projects/S-care/backend`, WSL OpenJDK21, 기존 Gradle Wrapper/default H2. 변경 전 103개 통과는 이전 실행 증거로만 참고했다.

```bash
env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./gradlew test --tests '*ExerciseRecordIntegrationTests.invalidEnumOrdinalsAreRejectedInsteadOfSelectingAnExercise' --console=plain
env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./gradlew build --console=plain
```

첫 명령 exit1, 1 test/1 failure(400 예상·201 실제), 오류 재현 성공. 기존 테스트 실패가 아니라 신규 테스트가 기존 결함을 드러낸 결과다. 원본의 지원 ExerciseType 계약에 맞춰 수정했으며 기대값은 완화하지 않았다. `/tmp/scare-original-repro.log`에 로컬 로그가 있다. 마지막 코드 변경 후 전체 빌드 결과를 아래에 기록한다.

변경 파일은 `ExerciseType.java`, `ExerciseRecordIntegrationTests.java`, 본 보고서다. 기존 untracked 기능 파일은 유지했다. Android/빌드 설정/의존성/공통 계약/Security 수정 없음. Commit/Push/PR/Merge/배포 없음. CI 없음, 앱/운영 DB/HTTPS 검증은 미실행이다. 원문 전체 요구사항 기준 Ready for Review는 NO(PARTIAL), 이번 오류 수정·테스트는 부분 검토 가능하다.

최종 빌드 결과: exit0, BUILD SUCCESSFUL in 1m35s, 7 tasks 중 6 executed/1 up-to-date. test 실제 실행, processTestResources NO-SOURCE, 테스트 제외 옵션 없음.

XML 집계: 14 suites / **109 tests**, failures 0, errors 0, skipped 0. 기존 103개 + 신규 통합 6개. 수정한 숫자 enum 회귀도 통과. 로그 `/tmp/scare-original-build.log`, XML `backend/build/test-results/test/`, HTML `backend/build/reports/tests/test/index.html`. 해당 결과는 마지막 코드 변경 후 실행했다. H2/MockMvc 범위이며 실제 MySQL·앱 E2E·HTTPS 검증이 아니다.

다음 순서: 공동 Calendar/timezone/월 집계 및 sessionDetails 의미 결정 → Calendar/MonthlySummary 및 세트 상세 구현·테스트 → Android 연결 → 원문 후속 DB/Email/Weekly 단계. 결정 전 가능한 기존 API 오류 수정과 독립적인 권한·경계 검증은 이번에 수행했다. 전체 상태는 PARTIAL로 유지한다.

---

## 작업 이력

아래 기록은 각 작업 당시의 상태다. 현재 상태는 위의 최신 진행표와 검증 결과를 기준으로 읽는다.

<details>
<summary>이전 작업 과정과 당시 검증 결과 펼치기</summary>


### Workout Record 구현·검증·Android 인계 보고서

#### A. 기준 및 범위

- 작업일: 2026-11-02 (Asia/Seoul). 사용자 제공 `scare_backend_agent_master_prompt_final.md` 전체를 읽고 적용했다.
- Branch: `feat/jaehui-workout-records`.
- HEAD 및 fetch 후 `origin/main`: `5402a668cdfcc0831f4f6123daa7ee5c4297802b`, 양쪽 차이 0/0.
- 최초 작업 트리는 깨끗했다. 기존 사용자 변경 없음. Commit/Push/PR/Merge/배포 없음.
- fetch는 최초 `.git/FETCH_HEAD` 읽기 전용 오류 후 권한을 받아 성공(exit 0).
- 목표: 인증된 작업 요청 시 귀속되는 운동 기록 생성·중복 방지·목록·상세 조회.
- 현재 결과: 기본 입력 DTO와 확정된 검증만 구현했다. API/DB/중복 방지/조회는 계약 결정으로 차단되어 있다. 이 문서는 완성된 저장 API의 명세가 아니다.

#### B. 확인한 현재 구현

Backend는 `domain/auth`, `domain/user`, `global` 구조이며 운동 기록 Controller/Service/Entity/Repository는 없다. 기존 Auth/User/Security를 변경하지 않았다. 기본 DB는 `application.properties`의 H2 메모리 DB이며 README의 MySQL 기본 실행 설명과 다르다. MySQL 드라이버는 있으나 이번 실행에서 실제 MySQL 연결은 하지 않았다.

공통 문서, 세 역할 프롬프트(common/backend/android-core), Auth 과거 보고서, 기존 Backend 코드·테스트와 관련 Android 소스를 확인했다. 과거 Auth 보고서의 17개 테스트 및 축약 프로필 응답은 현재 결과를 대체하지 않는다. Refresh/Logout 등 구현과 문서의 TBD 차이는 그대로 남겼다.

#### C. 변경 파일과 구현

경로는 저장소 루트 기준이다.

| 파일 | 내용 |
| --- | --- |
| `backend/src/main/java/com/scare/backend/domain/exerciserecord/ExerciseType.java` | 계약의 SQUAT/LUNGE/PUSH_UP/PLANK |
| `backend/src/main/java/com/scare/backend/domain/exerciserecord/dto/ExerciseRecordCreateRequest.java` | 계약 15~18절 기본 필드와 Bean Validation |
| `backend/src/test/java/com/scare/backend/domain/exerciserecord/ExerciseRecordCreateRequestTests.java` | 운동별 값 조합, 필수 필드, 음수·시간 경계, JSON 변환 검증 |
| `docs/workout-record-implementation-report.md` | 실행 기록, 차단 결정안, Android 인계 |

기본 DTO는 아직 Controller에 연결하지 않았다. 완성되지 않은 저장 기능을 공개하거나 임시 성공 응답을 반환하지 않는다. identity/세트/응답 계약 승인 후 확장·연결해야 한다.

- 필수: exerciseType, startedAt, endedAt, durationMs.
- endedAt >= startedAt, durationMs >= 0. 같은 시작·종료 시각과 실제 값 0을 허용한다.
- 반복 운동은 repetitionCount >= 0 필수, holdDurationMs는 null.
- Plank는 holdDurationMs >= 0 필수, repetitionCount는 null.
- UTC Instant와 monotonic duration을 분리하며 UTC 차이로 durationMs를 대체하지 않는다.
- score 범위·공식, feedback registry, 세트 정책을 새로 결정하지 않았다. score/feedbackCodes는 기존 기본 DTO 표현만 유지하며 서버 계산·저장은 없다.
- JSON에 검증용 boolean 속성이나 userId가 추가되지 않는다.
- 기존 API, DB 스키마, Security, 의존성, 빌드 설정과 공통 계약 상태 변경 없음.

#### D. 결정이 필요한 계약 — 모두 PROPOSED, 팀 논의 전·미구현

근거: `api-contract.md` 22/24/25/27/41절, `decision-log.md` TBD-005 및 반복 운동 PR 1 보충, `architecture.md` 57절 후속 검토 경계. Master Prompt 26/50/58/59/72절은 identity·스키마 등의 팀 논의 없는 확정을 금지한다.

##### D1. 저장 identity 및 응답 유실

현재 Android 부분 저장은 candidateId와 requestId를 구분한다. 최종 미저장 이후 다시 저장은 동일 candidateId/새 requestId, 결과 불명확 재시도는 둘 다 유지한다. 정상 목표 완료와 Plank에는 서버 저장용 identity가 없다.

추천안:

- 모든 저장 대상에 클라이언트가 생성·보존하는 UUID 문자열 candidateId를 필수로 추가한다. 인증 사용자 + candidateId를 논리 기록의 유일 키로 삼는다. requestId 단독 중복 방지는 사용하지 않는다.
- requestId는 전송 시도 UUID이며 recordId와 구분한다. recordId는 서버 Long/JSON Number를 제안한다(UI String id와 변환 필요). 대안은 서버 UUID/String이다.
- 같은 사용자/candidateId의 동일 payload 재전송은 기존 recordId를 반환한다. requestId는 payload 동등성 비교에서 제외한다. 동시 요청도 DB unique 제약으로 한 기록만 생성한다.
- 최초 생성 201, 기존 동일 기록 재응답 200, 다른 payload는 409 `EXERCISE_RECORD_IDEMPOTENCY_CONFLICT`를 제안한다. 이 오류 코드는 아직 구현되어 있지 않다.
- 응답 미수신은 OUTCOME_UNKNOWN이다. 저장 여부가 불명확한 상태에서는 동일 identity/payload의 재시도로 기존 recordId를 확인한다. 별도 결과 조회 API 추가는 대안이며 현재 계약에 없다.
- 일반 4xx/5xx나 조회 결과 없음만으로 과거·동시 시도의 NOT_SAVED_CONFIRMED를 보장하지 않는다. 최종 미저장 이후 운동 복귀를 지원하려면 늦은 요청을 차단하는 영속 attempt/candidate 상태 및 폐기 정책을 별도로 합의해야 한다. 단순 unique 제약만으로 이 보장이 생기지 않는다.

Android 영향: 정상 완료/Plank에도 identity 생성·보존, 불변 payload 재사용, 응답 매핑 필요. Backend 영향: unique 제약·동시 충돌 처리·payload 비교·필요 시 attempt 상태. 검증: 새 requestId 중복, 동시 요청, 다른 payload, 커밋 후 응답 유실, 늦은 요청, 다른 사용자 identity 분리.

결정 요청: 위 identity/recordId/응답 정책과 함께 최종 미저장 확정까지 이번 범위에 포함할지, 또는 그 기능을 보류하고 불명확 상태에서 안전한 재시도만 제공할지 결정해야 한다.

##### D2. 저장할 결과 및 DB 구조

현재 API 기본 요약에는 목표/세트/종료 사유가 없어 Android 상세 화면을 채울 수 없다. Master Prompt는 exercise_records/exercise_record_sets도 확정 스키마로 간주하지 않는다.

추천안: `exercise_records` 부모와 `exercise_record_sets` 자식 테이블, 소유자 FK, (user_id, candidate_id) unique, (record_id, set_number) unique, 부모·세트 한 트랜잭션. summary의 합계와 goal/세트/종료 사유를 저장하며 frame 데이터는 받지 않는다. 대안은 세트 JSON 또는 우선 요약만 저장(상세의 세트 정보는 미제공)이다.

추천 wire 확장 방향: completionReason은 GOAL_COMPLETED 또는 PARTIAL_RECORD_SAVED; RECORD_DISCARDED는 저장 대상 제외. repetitionsPerSet/holdDurationMsPerSet/setCount와 set별 실적은 운동별 nullable 의미를 유지한다. 미완료 세트 표현 및 0회 부분 저장의 허용 범위도 승인 필요. Plank 부분 저장은 제외한다. score=null 및 feedbackCodes=[]는 현재 Android 생산값이며, 비어 있지 않은 feedback wire registry와 non-null score 정책은 별도 결정 대상이다.

Android 영향: Candidate/Outcome → Network DTO 변환, 세트·목표·종료 사유 전송. Backend 영향: Entity/DB/합계·세트 Validation/rollback 테스트. DB 제품 또는 migration tool 신규 도입은 이번 범위 밖이다.

##### D3. 목록·상세

추천안: 0-based page=0, size=20, 최대 100, startedAt DESC 후 recordId DESC의 안정 정렬. 응답 `{content, page, size, totalElements, totalPages}`. 상세는 승인된 생성 필드와 recordId/createdAt을 반환. 없는 기록과 다른 소유자 기록 모두 404 `EXERCISE_RECORD_NOT_FOUND` 제안. 필터는 첫 구현에서 제외하거나 UTC Instant의 from 포함/to 제외만 별도 승인한다. LocalDate/calendar timezone은 자동 결정하지 않는다.

대안: cursor pagination 또는 다른 크기/응답 구조. Android 영향: 목록 DTO/페이지 요청/상세 에러 처리, LocalDate 변환 정책 별도 필요. Backend 영향: 조회 Repository/소유권 검사/정렬·페이지 경계 테스트.

#### E. Android 계약 대조 및 인계

정적 소스 확인이며 Android 빌드·앱 E2E 증거가 아니다.

| Android 소스 | 생산 데이터 / Backend 인계 |
| --- | --- |
| `session/WorkoutSaveCandidate.kt` | candidateId, goal, 완료 세트 목록, 현재 세트 횟수, UTC 시각, durationMs; totalRepetitions는 완료+현재 합계 |
| `session/WorkoutSessionController.kt` | UUID 기본 생성, retrySave는 새 requestId, retryUnknownSave는 기존 requestId 유지 |
| `session/WorkoutSessionOutcome.kt` | GOAL_COMPLETED 자체는 서버 저장 성공이 아님; RECORD_DISCARDED.toSummary()는 null; 부분 저장과 폐기는 모두 CANCELLED일 수 있음 |
| `presentation/exercise/plank/PlankSessionOutcome.kt` | 목표 완료 세트별 hold, acceptedHoldDurationMs 합계, UTC 시각, durationMs; candidateId/requestId 없음 |
| `analysis/common/ExerciseSessionSummary.kt` | 기본 summary 필드; UI DTO와 구분 |
| `ui/records/RecordsUiModels.kt` | id String, LocalDate, HoldSeconds 등은 표시 모델; API ms와 변환 필요. normal/abnormal/feedback을 임의 생성하지 말 것 |
| `ui/records/RecordsRootScreen.kt` | null calendar는 production Empty 상태 |

Android main 소스 및 version catalog에서 Retrofit/OkHttp/TokenStorage/exercise-records 연결을 찾지 못했다. 네트워크 DTO/Adapter와 실제 저장·조회 연결은 Android의 후속 작업이다.

기본 DTO 합성 예시(검증용, 운영 기록이나 실행 가능한 완성 API 요청이 아님):

```json
{
  "exerciseType": "SQUAT",
  "startedAt": "2026-11-02T09:00:00Z",
  "endedAt": "2026-11-02T09:02:00Z",
  "durationMs": 120000,
  "repetitionCount": 10,
  "holdDurationMs": null,
  "score": null,
  "feedbackCodes": []
}
```

Plank 변환은 exerciseType=PLANK, repetitionCount=null, holdDurationMs=acceptedHoldDurationMs이며 durationMs와 구분한다. 폐기 Outcome은 전송하지 않는다. 현재 서버 record 응답 예시는 제공할 수 없다(Endpoint 미구현, recordId/응답 미확정). D1~D3는 승인 후 실제 요청·응답 예시로 갱신해야 한다.

기존 인증·공통 오류 체계: JWT Bearer/current user, 401 AUTH_REQUIRED/AUTH_INVALID_TOKEN/AUTH_TOKEN_EXPIRED, 400 VALIDATION_ERROR, 409 RESOURCE_CONFLICT, 500 INTERNAL_SERVER_ERROR. UserService에는 탈퇴 사용자 403 USER_WITHDRAWN 검사가 있다. 아직 없는 RecordService가 이 검사를 제공한다고 가정하지 않는다. 신규 DTO는 HTTP에 연결되지 않았으므로 DTO 검증 통과를 Record API 오류/인증 테스트 통과로 간주하지 않는다.

Android 별도 검증: 정상 완료/부분 저장/Plank 저장 성공, 기록 폐기 미전송, 인증 만료, 같은 identity 재시도, 서버 커밋 후 응답 유실, 동시·늦은 응답, 불확실 상태의 운동 복귀 차단, 앱 재시작 시 identity 보존, 목록/상세·ms→표시 단위 변환. timeout을 NOT_SAVED_CONFIRMED로 매핑하면 안 된다.

#### F. 로컬 검증 증거

작업 디렉터리: `/mnt/d/workspace/projects/S-care/backend`, WSL bash, OpenJDK 21.0.12.1. Java toolchain 21, Wrapper Gradle 9.7.1, Spring Boot 4.1.1, H2 2.4.240, 기본(default) profile. 별도 integrationTest Task 정의 없음. 기존 test Task에 단위·Spring/MockMvc/JPA 통합 테스트 포함.

| 실행 | 결과 |
| --- | --- |
| `./gradlew build --console=plain` | exit 1, JAVA_HOME=/mnt/d/tools/jdk-21.0.2 경로가 유효하지 않음; 코드 실패 아님 |
| `env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./gradlew build --console=plain` (sandbox) | exit 1, Gradle wrapper 캐시 lock 쓰기 제한 |
| 동일 명령 (권한 허용 후) | exit 0, BUILD SUCCESSFUL, 7 tasks: 3 executed/4 up-to-date; test UP-TO-DATE이므로 새 테스트 실행 증거 아님 |
| `env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./gradlew test --rerun-tasks --console=plain` | exit 0, 기존 11 suites / 74 tests / failures 0 / errors 0 / skipped 0, 4 tasks 모두 executed; 변경 전 테스트가 실제 실행됨 |

기준 테스트 XML 시각은 2026-11-02T13:43:04Z~13:44:13Z. application.properties나 시스템 JAVA_HOME을 수정하지 않고 명령에만 JDK를 지정했다. build는 Backend 단독 모듈이며 Android Task를 실행하지 않았다.

최종 빌드 결과는 아래 후속 기록 참조. 결과 XML은 `backend/build/test-results/test/`, HTML은 `backend/build/reports/tests/test/index.html`이다. 원시 로그에는 기존 테스트의 인증 관련 데이터가 포함될 수 있으므로 팀 문서에 원문을 복사하지 않았다. 로컬 임시 로그: `/tmp/scare-backend-baseline.log`, `/tmp/scare-backend-baseline-tests.log`, `/tmp/scare-backend-final.log`. 임시 파일은 영구 보관 증거가 아니며 본 문서의 집계와 재현 명령을 사용한다.

| 범위 | 상태 / 이유 |
| --- | --- |
| 기존 Auth/User/Security 회귀 | PASSED — H2/MockMvc/JPA 기반 74개 |
| 운동 기록 DTO 단위/JSON | 최종 결과 후속 기록 |
| 기록 생성/소유권/목록/상세 HTTP | BLOCKED — D1~D3 계약 필요 |
| 기록 중복/동시성/응답 유실/rollback | BLOCKED — identity 및 영속 구조 필요 |
| 실제 MySQL 및 재시작 후 기록 보존 | BLOCKED — 기록 스키마/구현 및 합의된 테스트 DB 연결 환경 필요; H2 성공으로 대체하지 않음 |
| Android 앱 E2E/빌드/기기 | OUT_OF_SCOPE — Android 별도 검증 |
| Calendar/월간/주간/CI·AWS 구축 | NOT_APPLICABLE — 이번 범위 밖 |

#### G. 공통 계약·다른 영역 영향

공통 계약 변경 없음. TBD/PROVISIONAL을 FIXED로 승격하지 않았다. 기존 패키지 이동·리네임·의존성 추가 없음. Android 소스/설정/테스트/생성물 변경 없음. 신규 public endpoint가 없어 현재 Android API 동작 변화는 없다. D1~D3의 공동 결정과 이후 Android Adapter 구현이 필요하다. 기존 Auth 보고서와 역할 프롬프트는 덮어쓰지 않았다.

#### H. 완료 상태 및 재개 순서

- Backend 구현: PARTIAL — 확정 기본 입력 검증만 완료, 영속 저장·중복 방지·조회는 BLOCKED.
- Backend 로컬 검증: PARTIALLY_VERIFIED — 기존 회귀 및 신규 DTO 검증까지만; 저장 API/실제 DB는 미검증.
- Android 앱 실제 통합: OUT_OF_SCOPE.
- CI: NOT_CONFIGURED, 이번 작업에서 미구축.
- Ready for Review: NO (전체 목표 기준). 기본 DTO와 계약 제안은 부분 검토 가능.

다음 작업은 D1~D3를 Android/Backend 공동 검토로 확정하는 것이다. 승인 내용을 api-contract.md/decision-log.md에 반영한 뒤 Entity/원자적 저장/중복 처리 → JWT 소유권과 사용자 상태 검사 → 조회 → 필수 통합·동시성·rollback·응답 유실 테스트를 구현한다. 합의된 실제 MySQL 테스트 환경에서 보존·제약·동시성을 별도 검증하고 본 보고서를 갱신한다.

#### 최종 검증 및 변경 검토 기록

`env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./gradlew build --console=plain` 최종 실행 exit 0, BUILD SUCCESSFUL (1m 29s). 7 actionable tasks 중 6 executed / 1 up-to-date. `test`는 실제 실행되었고 `processTestResources`만 NO-SOURCE(별도 테스트 리소스 없음)였다. 테스트 제외 옵션 없음.

XML 집계: 12 suites, 88 tests, failures 0, errors 0, skipped 0. 기존 74개 + 신규 ExerciseRecordCreateRequestTests 14개. 신규 suite timestamp: 2026-11-02T13:46:04.772Z. DTO/JSON 검증은 PASSED이며 API/DB 검증은 아니다. 신규 Java 테스트에서 deprecated API 사용 안내가 출력되었으나 컴파일·테스트 실패는 없다.

마지막 코드 변경 후 위 빌드를 실행했다. 전체 목표의 PARTIAL/PARTIALLY_VERIFIED 및 Ready for Review NO 상태는 유지한다. 이번 실행에서 발생한 코드 테스트 실패 없음. 코드 diff/신규 파일을 검토했으며 기존 Auth/User/Security·Android·빌드/CI 설정을 변경하지 않았다. 신규 파일에는 실제 계정·토큰·Secret 또는 운영 데이터가 없다.

#### 2026-11-03 재점검 — 기능 완료와 입력 검증 완료 구분

사용자 요청에 따라 실제 소스와 계약의 정확한 위치를 재대조했다. Branch/HEAD는 A절과 같으며, 이번 시작 시 이전 작업의 enum/DTO/테스트/본 보고서가 untracked 상태로 남아 있었다. 모두 보존했다. 이번에는 원격 fetch를 다시 실행하지 않았으므로 원격 확인 시점은 A절의 이전 실행이다.

##### 실제 완료 범위

| 목표 | 실제 코드 | 상태 |
| --- | --- | --- |
| 기록 저장 | Controller/Service/Entity/Repository 및 저장 트랜잭션 없음 | 미구현 / BLOCKED |
| 중복 방지 | candidateId/requestId 입력·unique 제약·경합 처리·결과 확인 없음 | 미구현 / BLOCKED |
| 목록 조회 | Controller/Repository/query/page 응답 없음 | 미구현 / BLOCKED |
| 상세 조회 | Controller/소유권 조회/Response 없음 | 미구현 / BLOCKED |
| 기본 입력 검증 | ExerciseType + ExerciseRecordCreateRequest, 단위/JSON 테스트 | 구현됨; 저장 기능 완료가 아님 |

현재 DTO에는 production 호출자가 없으며, @Valid를 적용하는 운동 기록 Controller도 없다. 기존 SecurityConfig의 `/api/v1/**` 인증 규칙은 재사용 가능한 기반이지 운동 기록 소유권 검사 구현이 아니다. 기존 UserService의 탈퇴 검사가 미구현 RecordService에도 적용된다고 주장하지 않는다.

##### 이전 설명의 정정: 확정된 사항과 실제 함께 확인할 사항

아래 줄 번호는 이번 재점검 시점 파일 기준이다. D1~D3의 모든 세부 제안은 여전히 PROPOSED이다.

| 항목 | 정확한 위치와 현재 내용 | 확인 후 진행할 기능 | 선택지 / 추천안 |
| --- | --- | --- | --- |
| 서버 저장 identity·중복 및 결과 확인 | `docs/decision-log.md:1870`~1874: 후보 불변, 최종 미저장 후 같은 후보/새 요청, 불명확 시 같은 후보/요청; **실제 Backend 저장 결과 분류·중복 방지·결과 조회·영구 보존은 후속 계약·구현 대상**. `docs/api-contract.md:698`~707 기본 필드에는 identity가 없음 | 안전한 생성/중복 방지/재시도 | requestId 단독 키는 기존 재시도를 충족하지 못함. 사용자+candidateId unique, 동일 payload 기존 recordId 반환 추천. 대안 별도 세션 키. 다른 payload 처리와 재응답 status는 승인 필요 |
| 최종 미저장 확정 | `docs/decision-log.md:1871`~1875: 최종 미저장과 결과 불명확의 Android 전이는 확정, 서버 보장은 후속 계약 | 실패 후 운동 복귀를 허용하는 서버 보장, 늦은 요청 처리 | 영속 attempt 상태·종결 처리 구현 또는 최종 미저장 보장 보류. 우선 불확실 상태 유지/동일 요청 재시도 추천. timeout/일반 오류를 실패 확정으로 바꾸지 않음 |
| recordId JSON 타입/생성 응답 | `docs/api-contract.md:941`~968: **PROVISIONAL**, 생성 성공 **201 Created**, recordId 타입은 **Backend DB 설계 시 최종 확정** | 생성 응답 및 상세 path 타입 결정 | Long/JSON Number 또는 UUID/String; 기존 User와 일관된 Long 추천. 타입이 이미 String으로 확정된 것은 아님. 문서 자체는 DB 설계 단계에 위임하지만 Master Prompt 58절이 이번 Agent의 임의 확정을 추가로 금지 |
| 페이지 규격 | `docs/api-contract.md:992`~1025 및 `docs/decision-log.md:1576`~1592: pagination 사용은 **FIXED**, page 기준/size/sort/응답은 **TBD** | 목록 조회의 공개 요청·응답 | 0-based, 기본20/최대100, startedAt DESC+recordId DESC, content/page/size/totalElements/totalPages 추천. 대안 cursor 또는 다른 크기·형식 |
| 상세/목록 원소 응답 | `docs/api-contract.md:1073`~1109: **PROVISIONAL**, 기본 필드 후보 제시, 구체 DTO는 화면·Entity 설계 후 확정 | 상세 응답과 목록 원소 DTO | 우선 제시된 기본 요약 필드+recordId/createdAt 추천. 세트/목표 확장은 별도 단계 대안. 팀 논의 전 확장을 기본 기능의 필수 요구로 만들지 않음 |
| 스키마와 세트 저장 | 두 공통 문서에는 **exercise_records/exercise_record_sets 스키마가 TBD라는 직접 조항이 없음**. `api-contract.md:965`~966은 ID 타입 결정을 DB 설계에 위임, `decision-log.md:1596`은 migration tool TBD일 뿐. 명시적 제한은 사용자 Master Prompt **50절(1408~1430줄), 59절(1687~1719줄)**에서 옴 | 이번 지침 아래 Entity/DB 저장 모델 구현. 세트 확장만으로 기본 요약 저장 전체를 차단하지 않음 | 기본 summary 테이블부터 구현 또는 부모+세트 테이블 동시 구현. 첫 기능은 기본 summary 저장부터 추천하고 세트 확장은 별도 승인. 어떤 안이든 이번 Master Prompt의 스키마 결정 제한 해소 필요 |
| 목록 필터/캘린더 시간대 | `docs/api-contract.md:1029`~1047: exerciseType/startDate/endDate 후보 **TBD** | 해당 필터만; 필터 없는 기본 목록 전체의 차단 사유 아님 | 초기 필터 제외 추천. 필요 시 UTC Instant 범위 또는 timezone 포함 LocalDate 계약 선택 |
| score/feedback | `docs/api-contract.md:833`~919: score 공식·범위 TBD, score nullable; feedback **PROVISIONAL**. 698~707에서 둘 다 선택 필드 | 점수 계산/비어 있지 않은 feedback 정책만; 기본 저장 전체의 차단 사유 아님 | 현재 Android의 null score/빈 feedback 사용 가능. 임의 score 범위·code registry 생성 금지 |
| 오류 정책 | `docs/api-contract.md:1166`~1185: 문자열 code 및 기능별 확장 가능, NOT_FOUND 예시는 있음. 1212절 HTTP 의미는 고정 | 신규 오류 이름 자체가 전체 개발 차단 사유는 아님; 중복의 다른 payload 처리/타인 기록 403 vs 404는 공개 정책 결정 필요 | 누락·타인 기록 모두 404, 다른 payload 409 추천. 중복 충돌 상세 code는 identity 계약과 함께 승인 |

확정되어 있으므로 다시 승인받을 필요 없는 내용:

- POST 경로: `api-contract.md:645`~660 (**FIXED**).
- GET 목록 및 본인 기록만 반환: `api-contract.md:972`~988 (**FIXED**).
- GET 상세 및 Owner 검사: `api-contract.md:1051`~1069 (**FIXED**).
- 기본 요청 필드: `api-contract.md:677`~707; 운동별 null/0, 필수/음수/시간 검증: 711~831.
- JWT 기반 사용자 식별: `api-contract.md:254`~279, 1249~1268 (**FIXED**).
- 201 생성/200 조회 등의 HTTP 의미와 공통 오류 형식 자체는 이미 문서에 있음. 중복 재응답만 별도 결정 필요.

따라서 이전 D1~D3 전체를 모든 기능의 동일한 확인 목록으로 제시한 것은 지나치게 넓었다. 특히 필터·점수·세트 상세·migration tool 결정을 기본 요약 기능의 선행 조건으로 묶지 않는다. 저장과 상세는 identity/DB 모델/응답의 좁은 결정이 남아 있고, 목록은 여기에 페이지 규격 결정이 추가로 필요하다.

##### 이번에 계속 수행한 독립 검증

신규 파일: `backend/src/test/java/com/scare/backend/domain/exerciserecord/ExerciseRecordValidationMvcTests.java`.

- Spring MVC의 JSON binding → @Valid → 기존 GlobalExceptionHandler 연결을 실제 MockMvc로 검증한다.
- 네 운동의 유효 입력, null/단위 보존, malformed JSON/null body/필수 누락/잘못된 운동명·시각, 운동별 필드 조합·음수·시간 역전, 400 VALIDATION_ERROR 및 공통 오류 3개 필드/UTC timestamp를 검증한다.
- 10개 테스트 실행(4 운동 + 5 binding 입력 + 복합 제약 1개); 기존 DTO 14개와 합쳐 24개.
- 테스트 전용 `/test-only/summary-validation` echo harness이며 **production API가 아니다**. 성공 200은 harness 응답일 뿐 생성 API 계약을 결정하지 않는다. 별도 Security/DB는 연결하지 않았다. 저장·인증·소유권·동시성 성공으로 계산하지 않는다.
- production 코드 추가 변경 없음. 이 단계에서는 production 코드를 추가하지 않고, 확정된 입력 검증이 MVC와 연결되는지 확인했다. 저장·조회 기능은 이후 설계 논의와 구현 단계로 남겼다.

실행 디렉터리 `backend/`, 명령:

```bash
env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./gradlew test --tests 'com.scare.backend.domain.exerciserecord.*' --console=plain
env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./gradlew build --console=plain
```

대상 테스트: exit 0, BUILD SUCCESSFUL in 21s, 4 actionable tasks 중 2 executed / 2 up-to-date, test 실제 실행. processTestResources NO-SOURCE. 임시 로그 `/tmp/scare-record-review-tests.log`.

전체 빌드 집계는 아래에 추가한다. 기존 2026-11-02의 88개 결과와 이번 실행 결과를 구분한다. JDK/기본 H2 설정은 변경하지 않았다. Android/공통 계약/DB/Security/의존성/CI 변경 없음.

전체 빌드: exit 0, BUILD SUCCESSFUL in 1m 23s. 7 actionable tasks 중 test 1개 executed, 6개 up-to-date. test는 대상 제한 없이 새로 실행되었으며 processTestResources NO-SOURCE, 제외/skip 옵션 없음. XML 직접 집계: **13 suites / 98 tests / failures 0 / errors 0 / skipped 0** (기존 기반 74 + DTO 14 + MVC 10). 신규 MVC suite timestamp `2026-11-02T16:37:49.808Z` = 2026-11-03 01:37:49 KST. 로그 `/tmp/scare-record-review-build.log`, XML `backend/build/test-results/test/`, HTML `backend/build/reports/tests/test/index.html`.

최종 상태: Backend 전체 목표 **PARTIAL**, 네 핵심 기능 각각 **미구현/BLOCKED**. 입력 검증 구현·단위/JSON/MVC 연결 검증은 **PASSED**. Backend 로컬 검증 **PARTIALLY_VERIFIED** (저장 API/DB/동시성/응답 유실 미검증). Android 앱 실제 통합 **OUT_OF_SCOPE**, CI **NOT_CONFIGURED**, 전체 기능 Ready for Review **NO**. 공통 계약 변경 없음. 다음 단계는 위 표의 identity/최종 미저장 범위, 기본 스키마·ID/응답, pagination을 결정하고 저장부터 구현하는 것이다.

#### 2026-11-03 위임 설계 및 Backend 기능 구현

사용자가 신규 Backend 기능의 스키마·recordId·페이지 응답 설계를 위임했다. 앞선 BLOCKED 상태의 원인이었던 설계 제한은 이번 범위에서 해소됐다. 아래는 **사용자 위임에 따른 Backend 구현 결정**이며 팀 공동 FIXED 승격이 아니다. 기존 보고서의 미구현/BLOCKED 표는 이전 시점 기록이다.

##### 구현 결정과 근거

- 기존 POST/GET 목록/GET 상세 경로와 기본 요청 8개 필드를 유지한다.
- `exercise_records`: Long identity PK, users FK owner_id, candidate_id varchar(128), started_at, created_at, payload CLOB. 사용자+candidate_id unique 제약. 확정된 요약만 저장하며 세트/목표/종료 사유 확장은 보류한다.
- payload는 기존 DTO 전체의 JSON 스냅샷이다. score/feedback을 계산하거나 registry를 임의 생성하지 않고 입력 표현을 보존한다. 조회·정렬에 필요한 owner/start/id는 별도 컬럼이다. 현재 H2에서 단순한 구조로 summary를 보존하며 JPA Entity를 응답으로 노출하지 않는다. 향후 필드별 통계·MySQL 이전 시 구조와 migration은 별도 검토한다.
- recordId는 Long/JSON Number. 기존 User ID와 같은 방식을 사용한다. createdAt은 서버 UTC Instant.
- `X-Candidate-Id` 선택 헤더: `[A-Za-z0-9._:-]{1,128}`. candidateId를 사용자 범위의 논리 저장 identity로 사용한다. 기존 body 사용을 유지하기 위해 헤더 생략 요청은 서버 UUID를 발급한다. **헤더 없는 요청 사이의 중복 방지는 보장하지 않는다.** 안정적인 재시도는 반드시 같은 헤더와 같은 불변 payload를 사용해야 한다.
- requestId는 저장 unique 키가 아니다. Android가 전송 시도 ID를 바꾸더라도 같은 candidateId를 헤더로 보내면 한 기록이다. 이 구현은 requestId별 영속 상태나 최종 미저장 보장을 제공하지 않는다.
- 사용자 행 PESSIMISTIC_WRITE lock을 같은 트랜잭션에서 획득하여 사용자별 저장을 직렬화한다. 단순히 JVM lock에 의존하지 않는다. DB unique 제약은 추가 방어다. 소규모 앱의 단순성과 경합 처리 명료성을 우선했다. 사용자별 서로 다른 후보 저장도 직렬화되는 비용이 있다.
- 동일 후보/동일 DTO 재시도는 같은 recordId와 저장된 createdAt을 반환한다. 생성 및 재시도 모두 기존 201 응답 의미를 유지한다. Location은 `/api/v1/exercise-records/{recordId}`. null feedback과 빈 배열, 배열 순서는 서로 다른 payload로 비교한다. 이를 재시도 중 바꾸지 않는다.
- 동일 후보/다른 payload: 409 `EXERCISE_RECORD_IDEMPOTENCY_CONFLICT`.
- 목록: page=0, size=20 기본, page>=0, 1<=size<=100. startedAt DESC, id DESC로 안정 정렬. `{content,page,size,totalElements,totalPages}`. 임의 sort/filter는 제공하지 않는다.
- 목록/상세 응답 원소: recordId, 기존 기본 DTO 8개 필드, createdAt. 타인 기록과 없는 기록 모두 404 `EXERCISE_RECORD_NOT_FOUND`.
- 누락·잘못된 JWT는 기존 Security 사용. 사용자 존재/탈퇴 여부는 각 서비스에서 다시 검사한다. 사용자는 body userId가 아닌 principal로 식별한다. 잘못된 page/size/id/후보 헤더는 400 VALIDATION_ERROR.

##### 변경 파일

기존 `domain/exerciserecord` 내에 ExerciseRecordEntity, ExerciseRecordRepository, ExerciseRecordService, ExerciseRecordController를 추가했다. dto에 ExerciseRecordResponse/ExerciseRecordPage를 추가했다. CreateRequest의 과거 미연결 설명을 갱신했다. ExerciseRecordIntegrationTests를 추가했다. 기존 Auth/User/Security·빌드·의존성·Android 소스 수정 없음.

##### Android 인계

기존 Candidate/Outcome → 기본 summary DTO로 변환한다. 반복 운동 부분 저장의 candidateId는 `X-Candidate-Id`에 넣는다. 정상 목표 완료와 Plank outcome에는 현재 서버 저장 identity가 없으므로 **Android 어댑터가 저장 후보 UUID를 한 번 생성하고 재시도 동안 보존하는 후속 작업이 필요하다**. 이번에는 Android 코드를 수정하지 않았다. 기존 기본 body만으로 생성·조회는 가능하지만 안전한 재시도에는 헤더 연결이 필요하다.

```http
POST /api/v1/exercise-records
Authorization: Bearer <access-token>
X-Candidate-Id: candidate-example-001
Content-Type: application/json
```

```json
{"exerciseType":"SQUAT","startedAt":"2026-11-03T09:00:00Z","endedAt":"2026-11-03T09:02:00Z","durationMs":120000,"repetitionCount":10,"holdDurationMs":null,"score":null,"feedbackCodes":[]}
```

201 응답은 같은 요약 필드와 숫자 recordId, createdAt을 포함한다. 응답의 recordId로 상세를 조회한다. 목록 원소도 같은 형태다. 위 값은 합성 예시이며 실제 토큰·사용자 정보가 아니다. Plank는 repetitionCount=null, holdDurationMs=acceptedHoldDurationMs를 사용한다. RECORD_DISCARDED는 보내지 않는다. 현재 schema는 세트별 기록·완료 사유를 보존하지 않으므로 UI 상세의 해당 영역은 별도 확장 전까지 표시할 근거가 없다.

성공 201의 recordId를 받아 SAVED로 연결한다. timeout/연결 실패/일반 500은 OUTCOME_UNKNOWN으로 처리하고 같은 candidate/payload로 재시도한다. 409 payload 충돌은 입력 불일치 해결이 필요하며 새 후보로 자동 우회하지 않는다. 401은 기존 토큰 재발급 흐름을 따른다. 일반 오류·404만으로 NOT_SAVED_CONFIRMED를 만들지 않는다. 서버가 최종 미저장 및 이후 늦은 요청 차단을 보장하는 기능은 이번 기본 저장 API에 없다. 따라서 Android의 실패 후 운동 복귀 상태와 연결할 때 이 제한을 유지해야 한다.

##### 검증 방법

`backend/`, WSL JDK21, 기존 Wrapper와 default H2 설정으로 다음을 실행했다.

```bash
env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./gradlew build --console=plain
```

ExerciseRecordIntegrationTests는 실제 Spring Security/MockMvc/JPA/H2를 사용한다. 정상 repetition/Plank, 기존 body 호환, 본인 목록·상세, 같은 후보 재시도, 다른 payload 409, 다른 사용자 접근 404/목록 분리, 미인증/잘못된 토큰/탈퇴, 페이지 범위, 동시 4요청의 한 recordId, 첫 응답 폐기 후 재시도, 외부 트랜잭션 rollback 후 기록 없음 검증을 포함한다. 응답 유실은 응답을 무시하고 다시 요청하는 모사이며 실제 네트워크 장애 주입은 아니다. rollback은 부모 summary 단일 행 기준이며 세트 테이블은 없다.

H2 메모리 데이터는 프로세스 종료 시 사라진다. 이 구현의 저장은 실행 중 DB 영속 계층에 대한 저장이며 서버 재시작 후 영구 보존을 보장하지 않는다. 실제 MySQL/재시작 보존/Android 앱 E2E/CI·배포는 이번에 수행하지 않는다.

최종 결과: **BUILD SUCCESSFUL**, exit 0, 1m37s. 7 actionable tasks 중 6 executed / 1 up-to-date, test 실제 실행, processTestResources NO-SOURCE. XML 직접 집계 **103 tests / failures 0 / errors 0 / skipped 0**. 기존 98개 + 신규 통합 5개. 통합 suite timestamp `2026-11-02T16:56:07.223Z` (KST 11월3일). 로그 `/tmp/scare-record-implemented.log`, XML `backend/build/test-results/test/`, HTML `backend/build/reports/tests/test/index.html`. 기존 DTO 테스트의 deprecated API 안내와 JVM CDS 경고가 있으나 실패 없음. 마지막 코드 변경 이후 실행 결과다.

완료 상태: 이번에 위임받은 **H2 기본 summary 생성·후보 identity 기반 중복 방지·목록·상세 구현 COMPLETE**, 해당 로컬 자동 검증 **VERIFIED**. 서비스 전체의 운영 영속성/Android 연동 완료를 뜻하지 않는다. MySQL와 재시작 보존은 미검증이며 현재 인메모리 실행에서는 보장하지 않는다. Android 앱 실제 통합 OUT_OF_SCOPE, CI NOT_CONFIGURED. 현재 범위 Ready for Review YES. Git commit/push/PR/merge/배포 수행 없음.

다음 작업: Android 어댑터에서 X-Candidate-Id 및 기존 토큰을 연결하고, 응답 유실 재시도/정상 완료/Plank 저장을 앱에서 검증한다. 별도 요청 시 세트·목표·종료 사유 확장, 최종 미저장 종결 계약 및 실제 DB 보존을 다룬다. 공동 API 문서의 FIXED/PROVISIONAL 상태는 바꾸지 않았다.

</details>
