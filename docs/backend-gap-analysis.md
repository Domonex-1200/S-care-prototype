# Backend 요구사항 차이 분석 — 초안

작성일: 2026-11-09 (Asia/Seoul). **조사 결과 및 검토 초안**이며 신규 API·DBMS·팀 공동 계약의 승인을 뜻하지 않는다. 애플리케이션 구현은 이번 범위에 포함하지 않는다.

관련 산출물: [API 제안](backend-api-proposal.md), [개발 계획](backend-implementation-plan.md).

## 1. 조사 기준과 자료

| 항목 | 확인 결과 |
|---|---|
| 저장소 | `https://github.com/IK-DWI/S-care.git` (origin fetch/push 동일) |
| 조사 브랜치 | `docs/backend-gap-analysis` — 기존 조사 브랜치 유지 |
| HEAD | `98ef4adc384a5ad1f37b558f39337fc670e06132` |
| fetch 후 origin/main | `98ef4adc384a5ad1f37b558f39337fc670e06132`, PR #46 merge |
| 비교 | `git rev-list --left-right --count HEAD...origin/main` → `0 0`, tracked diff 없음 |
| 시작 상태 | `git status`: clean, staged/unstaged/untracked 변경 없음 |
| Git 작업 | fetch만 수행. reset/restore/stash/checkout/commit/push/PR 없음 |

`git fetch origin`은 처음 `.git/FETCH_HEAD` 읽기 전용 오류로 실패했고 권한 승인 후 성공했다. 이후 원격 추적 참조로 비교했다. 과거 문서의 `5402a66`, `72382a5`는 이번 최신 기준 커밋이 아니다.

저장소 전체 파일 검색에서 루트 `AGENTS.md`만 발견했고 Backend/Android 하위 AGENTS.md는 없었다. README 및 docs의 api-contract, architecture, development-guidelines, git-workflow, decision-log, workout-record-implementation-report, workout-record-pending-decisions를 확인했다. current-implementation-status, routine-requirements, development-roadmap, auth-implementation-report 및 common/backend/android-core 역할 Prompt도 참고했다. 요청된 저장소 문서는 모두 존재하며, 동일 이름의 기존 산출물 3개는 없었다.

원본은 과거 보고서에 적힌 외부 경로 `/mnt/d/md/scare_backend_agent_master_prompt_original.md`에서 실제 읽었다(75개 절). 파일 제목은 「S-care Backend 개발 AI Agent Master Prompt」이며, 요청의 「개발 인수인계 및 후속 개발」과 제목이 다르다. **이 파일에는 루틴 정책 1~35가 없다.** 따라서 원문 §1~75의 기존 운동 기록 요구에 현재 사용자 요청과 저장소 [routine-requirements.md](routine-requirements.md)의 R01~R35를 보충 적용했다. 별도 개정 Master Prompt와의 완전한 동일성은 확인 불가다. 원문의 §62 루틴 제외는 현재 명시적 루틴 조사 요청 및 최신 R 정책으로 보충된다. 새 코드 구현을 허용한다는 뜻은 아니다.

문서에 DECIDED로 기록된 제품 정책과 실제 팀 전체의 별도 승인 증빙은 구분한다. 본 조사는 저장소가 선언한 DECIDED를 인용하며 회의/외부 승인 완료를 추가 추정하지 않는다. API FIXED 여부는 api-contract의 기존 표시를 유지한다.

## 2. 상태와 근거 색인

구현 상태는 **구현됨 / 부분 구현 / 미구현 / 확인 불가**로 분류한다. 구현됨도 실행 검증·영속 DB 지원 완료와 다르다. 계약 상태는 **기존 계약 명시됨 / 신규 계약 미확정 / 기존 계약 변경 협의 필요 / 문서와 코드 불일치**로 별도 기록한다. 아래 근거 ID는 표의 경로·클래스·메서드를 가리킨다. 경로는 저장소 루트 기준이다.

| ID | 파일·항목 및 관측 |
|---|---|
| B-A | `backend/src/main/java/com/scare/backend/domain/auth/AuthController.java`, `AuthService.java`: sendCode/verifyCode/signup/login/reissue/logout. Refresh 조건부 삭제 Rotation, 로그아웃은 전달한 Refresh 삭제. DTO는 `domain/auth/dto/*`, 저장은 `domain/user/EmailVerificationEntity`, `RefreshTokenEntity` 및 Repository |
| B-U | `backend/src/main/java/com/scare/backend/domain/user/UserController.java`, `UserService.java`, `UserEntity.java`, `UserRepository.java`, `dto/*`: getMe/updateProfile/changePassword/withdraw. PATCH null 유지, 비밀번호 변경·탈퇴 시 Refresh 전체 삭제, WITHDRAWN 논리 탈퇴 |
| B-S | `backend/src/main/java/com/scare/backend/global/security/{SecurityConfig,JwtAuthenticationFilter,JwtTokenProvider,JwtPrincipal}.java`: Bearer principal, `/api/v1/**` 보호, auth 경로 공개 후 Refresh body 검증, Access 15분/Refresh 30분. 기기 실행 권한은 없음 |
| B-R | `backend/src/main/java/com/scare/backend/domain/exerciserecord/ExerciseRecordController.java`: create/list/detail. page/size/id만 수신; 날짜·루틴 경로 없음 |
| B-I | 같은 경로 `ExerciseRecordService.java`: create/currentUser, 사용자 PESSIMISTIC_WRITE, 후보 조회 및 DTO equals 비교. `ExerciseRecordEntity.java`: owner/candidate unique·Long IDENTITY·startedAt·createdAt·`@Lob String payload`; `ExerciseRecordRepository.java`: owner 조건 목록/상세/후보 조회 |
| B-D | 같은 경로 `dto/ExerciseRecordCreateRequest.java`: 시간 순서·비음수·rep/hold 배타 검증; Response/Page DTO는 기본 요약만. 세트·목표·종료 사유·execution ID 없음 |
| B-DB | `backend/build.gradle.kts`, `src/main/resources/application.properties`: Java21/Boot4.1.1, MySQL/H2 runtime driver, PostgreSQL driver 없음. H2 mem/H2Dialect/ddl-auto=update, DB별 실행 profile 및 migration 없음 |
| B-N | `backend/src/main/java/com/scare/backend/domain/` 전체와 Android main 소스의 Routine/Checkpoint/WorkManager/실행 권한 검색: 루틴 Domain/Controller/Entity/영속 동기화 구현 없음. 이름 검색만이 아니라 기존 Controller/DTO/Repository도 비교 |
| A-O | `android/app/src/main/java/com/scare/app/session/{WorkoutSessionController,WorkoutSessionOutcome,WorkoutSaveCandidate}.kt`: 목표·세트·부분 실적·저장 attempt·폐기 모델. `presentation/exercise/plank/{PlankSessionOutcome,PlankHoldRuntime}.kt`: 정상 목표 완료·accepted hold. 플랭크 부분 완료 Outcome 없음 |
| A-M | `android/app/src/main/java/com/scare/app/data/mapper/ExerciseRecordMapper.kt`: RecordSaveSnapshot.from(candidate/outcome), 안정 후보 UUID·불변 payload. 폐기 summary는 전송 불가. 서버 DTO는 `data/remote/RecordDtos.kt`, `ExerciseRecordApi.kt` |
| A-P | `android/app/src/main/java/com/scare/app/data/repository/ExerciseRecordRepository.kt`: createRecord/listRecords/getRecord, 메모리 후보 Map·Mutex·토큰 fingerprint, timeout/5xx UNKNOWN. `presentation/records/CompletedRecordPersistence.kt`, `presentation/exercise/session/WorkoutRecordSaveAdapter.kt`: 완료 저장/중도 저장 경계 |
| A-V | `android/app/src/main/java/com/scare/app/ui/exercise/live/LiveExerciseDisplay.kt`: SAVE_AND_EXIT/RETRY_SAVE 비활성. `presentation/navigation/AppNavigationViewModel.kt#canLogout`: Session/Result/저장 대기 이탈 제한 |
| A-R | `android/app/src/main/java/com/scare/app/presentation/records/{RecordsViewModel,ServerRecordMapper}.kt`: 전체 페이지 수집, startedAt를 기기 ZoneId로 달력 표시. 서버에 없는 세트/종료 상태/비율을 만들지 않음 |
| A-A | `android/app/src/main/java/com/scare/app/data/auth/InMemoryAuthSession.kt`, `android/app/src/main/java/com/scare/app/presentation/auth/AppIntegrationViewModel.kt`: 메모리 인증·공유 저장 경계. 프로세스 재시작 복원·자동 refresh 없음 |
| C | `docs/api-contract.md` §4/14~27/32/44/45: 기존 단위·경로·관측값 및 신규 루틴 TBD |
| R | `docs/routine-requirements.md` R01~R35 및 「상태와 기존 개별 운동의 경계」: 제품 DECIDED, 구현 PLANNED, 기술 계약 TBD |
| T | `backend/src/test/java/com/scare/backend/` 하위 AuthIntegrationTests, UserIntegrationTests, ExerciseRecordIntegrationTests, ExerciseRecordCreateRequestTests, ExerciseRecordValidationMvcTests, SecurityConfigTests, JwtTokenProviderTests, ServiceTransactionTests 등. 이번 실행은 §7 참조 |

## 3. 현재 기능과 계약의 별도 판정

| 기능 | 구현 상태 | 계약 상태 | 근거·차이 및 검증 경계 |
|---|---|---|---|
| 기존 Auth/User/JWT/소유권 | 구현됨 | 기존 계약 명시됨 + 일부 신규 계약 미확정 | B-A/U/S, C §9~13/38/44. Refresh/Logout/가입 필드·만료의 공동 승인 TBD, Login 응답 PROVISIONAL. 구현을 삭제하거나 FIXED 승격하지 않음. T로 로컬 검증 |
| 이메일 실제 발송·rate limit | 미구현 | 신규 계약 미확정 | B-A sendCode는 개발 로그. 원문 §10/52의 운영 후속 범위 |
| 기본 운동 기록 생성·목록·상세 | 구현됨 | 기존 계약 명시됨 | B-R/I/D, C §14/23/26 FIXED. 상세 응답·페이지 세부는 PROVISIONAL/TBD + §44 관측값, 기존 위임 구현 보존 |
| X-Candidate-Id 멱등 저장 | 구현됨 | 기존 계약 명시됨 | B-I, C §44. 같은 owner/key/DTO → 기존 ID와 createdAt, 둘 다 201. 다른 payload 409. 헤더 생략 시 UUID라 재전송 중복 가능. requestId는 서버 저장키 아님 |
| 최종 미저장·취소·결과 조회·늦은 저장 차단 | 미구현 | 신규 계약 미확정 | B-R/I는 candidate 상태 조회/종결 없음. 행 없음/404만으로 늦은 요청 미저장 확정 불가 |
| 기록 세트·목표·종료 사유 상세 확장 | 부분 구현 | 신규 계약 미확정 | 기본 상세 B-D는 있음, 추가 필드 없음. A-O의 목표/세트가 A-M 변환 시 기본 합계로 축소. 원문 §37~38/59 |
| 날짜 필터·서버 달력·월간 집계 | 미구현 | 신규 계약 미확정 | B-R page/size뿐, C §25 TBD. A-R 클라이언트 달력·일부 집계는 구현됨, 서버 집계와 다름 |
| Android 정상 완료·플랭크 POST/GET | 구현됨 | 기존 계약 명시됨 | A-M/P/R. Long 숫자 ID·201·기존 페이지 유지. 코드 확인 및 Android 기존 테스트 확인, 이번 Android 실행/E2E 미검증 |
| Android 중도 저장 | 부분 구현 | 기존 계약 변경 협의 필요 | A-O/P/V. Adapter/상태 모델 있으나 Live 비활성. 서버 종료 확인·409 UX 미정 |
| 루틴 CRUD·복사·기본 루틴·실행/스냅샷 | 미구현 | 신규 계약 미확정 | B-N, R, C §45. 기존 운동 Session은 재사용 기반으로만 구현됨 |
| 세트 체크포인트·부분 수행·skip·중도 종료 | 부분 구현 | 기존 계약 변경 협의 필요 | A-O의 반복 실적만 기반, B-D에 연결 없음. 플랭크 기존 부분 저장 미지원과 R04/R35 연결 협의 |
| 루틴 중단·재개·하나의 활성 실행·권한 전환 | 미구현 | 신규 계약 미확정 | B-N/B-S. JWT는 로그인 신원이며 실행 lease/세대가 아님 |
| 루틴 삭제 제한·과거 보존 | 미구현 | 신규 계약 미확정 | B-N. User 논리 탈퇴 구현과 별도 |
| 영속 DB 및 재시작 보존 | 부분 구현 | 신규 계약 미확정 | JPA/H2와 MySQL driver는 있음, 연결 profile/선정 DB/실DB migration·보존 검증 없음. PostgreSQL 연결 준비도 없음 |
| 원본과 최신 개정 Prompt 동일성 | 확인 불가 | 신규 계약 미확정 | 발견 파일의 제목·내용 범위 차이. R표는 저장소 정책 출처로 명시 |

## 4. R01~R35 추적표

모든 행의 제품 정책은 R 문서상 DECIDED다. 계약 열은 **API·상태·DB 기술 계약**이며 제품 정책 미정이라는 뜻이 아니다. 구현 열은 해당 정책 전체의 상태이고 기존 단일 운동 기반만 있으면 부분 구현으로 표시한다. B=Backend, A=Android, D=DB. Rnn은 원문 정책 위치도 가리킨다. 아래 정책의 루틴 검증은 모두 미검증이며 기존 H2 테스트 통과로 대체하지 않는다.

| 정책 | 요구 | 구현 상태 | 계약 상태 | 관련 범위 | 근거 | 후속 작업 |
|---|---|---|---|---|---|---|
| R01 | 항목 단독 실행·전체 순차 실행 | 부분 구현 | 신규 계약 미확정 | B 실행/A Session 연결/D 연결키 | R01, A-O, B-N | 단독 실행 출처와 전체 실행 모델 분리 |
| R02 | 기본·개인 루틴 | 미구현 | 신규 계약 미확정 | B 조회 CRUD/A 편집/D 템플릿 | R02, B-N | 기본 콘텐츠·개인 소유 모델 |
| R03 | 완료 확인 후 다음 운동 수동 시작 | 미구현 | 신규 계약 미확정 | B 전이/A 확인 UI/D 현재 항목 | R03, B-N | 완료와 다음 시작 별도 이벤트 |
| R04 | 중도 종료 시 완료/진행 실적 저장, 미시작 기록 없음 | 부분 구현 | 기존 계약 변경 협의 필요 | B 원자성/A 부분 캡처/D 기록 | R04, B-D, A-O/V | 종료 사유·진행 세트·플랭크 확장 |
| R05 | 전체 실행·개별 기록 동시 보존 | 부분 구현 | 신규 계약 미확정 | B 연계/A 표시/D FK | R05, B-I/N | execution/item/attempt와 record 연결 |
| R06 | 같은 종목 여러 배치 | 미구현 | 신규 계약 미확정 | B 항목키/A 순서/D 유일키 | R06, B-N | exerciseType 아닌 item ID로 식별 |
| R07 | 운동 사이 휴식 타이머·수동 시작 | 미구현 | 신규 계약 미확정 | A 타이머/B 설정/D 스냅샷 | R07, A-O, R 경계 | 기존 세트 자유 휴식과 분리 |
| R08 | 기본 원본 유지·복사 후 수정 | 미구현 | 신규 계약 미확정 | B 복사 권한/A UI/D 출처 | R08, B-N | 템플릿 불변·복사 생성 API |
| R09 | 개인 루틴 계정 저장 | 미구현 | 신규 계약 미확정 | B owner/A CRUD/D 루틴 | R09, B-N, B-S | principal 소유권 적용 |
| R10 | 시작 전 건너뜀 | 미구현 | 신규 계약 미확정 | B 전이/A UI/D 상태 | R10, B-N | skip은 항목만 종결·개별 record 미생성 |
| R11 | 앱 종료 후 재개·부분 안내·운동 재시작 | 부분 구현 | 기존 계약 변경 협의 필요 | B 상태/A Outcome·재시작/D attempt | R11, A-O/P, B-N | 기존 실적 유지와 새 시도 중복 계산 방지 |
| R12 | Backend 진행 저장 | 미구현 | 신규 계약 미확정 | B checkpoint/A 전송/D 내구성 | R12, B-D/N | 확정 revision·진행 저장 |
| R13 | 사용자 확인 후 기기 권한 전환 | 미구현 | 신규 계약 미확정 | B 권한/A 확인/D 세대 | R13, B-S/N | JWT와 별도 실행 권한 설계 |
| R14 | 계정당 활성/재개 실행 하나 | 미구현 | 신규 계약 미확정 | B 시작 동시성/A 안내/D 제약 | R14, B-N | pause도 활성 슬롯 유지 |
| R15 | skip 포함 실행은 부분 완료 | 미구현 | 신규 계약 미확정 | B 종결/A 결과/D 상태 | R15, B-N | 완료/부분/종료 판정 규칙 |
| R16 | 수정은 다음 실행, 현재 스냅샷 유지 | 미구현 | 신규 계약 미확정 | B 복제/A 실행 목표/D 불변 스냅샷 | R16, B-N | 시작 트랜잭션에서 템플릿 버전 복제 |
| R17 | 루틴 삭제해도 과거 기록 보존 | 미구현 | 신규 계약 미확정 | B 삭제/A 이력/D FK·보존 | R17, B-N | cascade 금지·스냅샷 독립 보존 후보 |
| R18 | 활성/재개 중 루틴 삭제 제한 | 미구현 | 신규 계약 미확정 | B 잠금/A 거절 UI/D 원자성 | R18, B-N | 삭제 대 시작 경합 검사 |
| R19 | 세트/운동 완료·skip 체크포인트 | 부분 구현 | 신규 계약 미확정 | B 멱등 확정/A 세트 이벤트/D 트랜잭션 | R19, A-O, B-D/N | 세트 로컬 완료를 서버 저장과 분리 |
| R20 | 실패 시 로컬 보관·자동 재시도 | 부분 구현 | 신규 계약 미확정 | A 내구성 큐/B 재시도/D 명령 보존 | R20, A-P | 메모리 재시도를 디스크 보관으로 확장 |
| R21 | 백그라운드·재실행 동기화 | 미구현 | 신규 계약 미확정 | A 작업 스케줄/B 결과조회/D journal | R21, B-N, A-P | WorkManager 등 방식 협의·프로세스 종료 검증 |
| R22 | 기존 기기 동기화 완료 후 정상 전환 | 미구현 | 신규 계약 미확정 | B handoff/A 큐 drain/D 확정 토큰 | R22, B-N | watermark·동결·확인 절차 합의 |
| R23 | 기존 기기 불가 시 마지막 확정 상태 강제 복구 | 미구현 | 신규 계약 미확정 | B 세대 교체/A 손실 안내/D 확정 상태 | R23, B-N | 명시적 사용자 확인·마지막 ack 표시 |
| R24 | 시작은 online, 실행 중 offline 허용 | 미구현 | 신규 계약 미확정 | B 시작 승인/A 로컬 계속/D 권한 | R24, B-N, A-P | offline 진행과 서버 확정값 분리 |
| R25 | 재실행 후 Backend 권한 확인 | 미구현 | 신규 계약 미확정 | B 검증/A 인증 복원/D 실행 권한 | R25, B-N, A-A | 신원 복원 후 실행 권한 재획득 |
| R26 | 강제 복구 후 이전 요청 반영 금지 | 미구현 | 신규 계약 미확정 | B fencing/A 충돌 보관/D 원자성 | R26, B-S/N | old epoch를 세트·종결·우회 기록에도 검사 |
| R27 | 충돌 기록은 사용자 직접 삭제 | 미구현 | 신규 계약 미확정 | A 보관 UI/B 충돌 응답/D 보존 식별 | R27, A-P | 자동 삭제/새 후보 우회 금지 |
| R28 | 기록 화면 동기화 문제 영역 | 미구현 | 신규 계약 미확정 | A 관리 UI/B 상태코드/D 관련키 | R28, A-R/P | 서버 이력과 로컬 충돌 구분 표시 |
| R29 | 로그아웃 후 계정별 보관·타 계정 접근/전송 차단 | 부분 구현 | 기존 계약 변경 협의 필요 | A 계정 파티션/B owner/D 분리 | R29, A-P/A-A, B-S | 토큰 fingerprint만으로 영속 계정 격리 보장 불가 |
| R30 | 루틴 중 로그아웃 허용·일시 중단 보존 | 미구현 | 기존 계약 변경 협의 필요 | B 중단·auth/A navigation/D 보존 | R30, A-V, B-A | canLogout 경계와 offline 로그아웃 합의 |
| R31 | 로그아웃/앱 종료 중단 시간 제외 | 미구현 | 기존 계약 변경 협의 필요 | B 시간 검증/A monotonic 구간/D interval | R31, R 경계, A-O, B-D | 루틴 시간 별도, 단일 durationMs 정책 유지 |
| R32 | 일시 중단 무기한 유지 | 미구현 | 신규 계약 미확정 | B 만료 정책/A 복원/D 보존 | R32, B-N | TTL로 활성 슬롯 해제하지 않음 |
| R33 | Home 상단 이어서 하기 | 미구현 | 신규 계약 미확정 | A UI/B 현재 실행 조회/D 슬롯 | R33, B-N | 현재 실행 요약·권한 확인 연결 |
| R34 | 진행률/달성률 분리·중복 항목 별도 계산 | 미구현 | 신규 계약 미확정 | B 비율/A 표시/D 항목 분모 | R34, B-N | terminal 비율과 목표 달성 비율 분리 |
| R35 | 일부 세트 수행 후 다음 항목·진행률만 포함 | 부분 구현 | 기존 계약 변경 협의 필요 | B 부분 종결/A 실적/D 세트·상태 | R35, A-O/V, B-D | 부분 Outcome/서버 승인 후 수동 이동 |

## 5. 반드시 남겨둘 미결정 사항과 충돌

| ID | 사실·미결정 사항 | 선택지·영향 / 결정 주체 |
|---|---|---|
| D01 | UTC Instant/ms는 기존 계약. 날짜 귀속·사용자 시간대·월 경계·집계 대상은 미정 | IANA timezone 명시 + startedAt 지역 날짜 후보 / 프로필 또는 서비스 고정 timezone 대안. 부분 기록·0실적·루틴과 개별 기록 이중 집계 여부 공동 결정. Android 현재 기기 ZoneId 달력 영향 |
| D02 | 목표·완료 세트·진행 세트·종료 사유가 서버 DTO에 없음 | 선택 sessionDetails / 별도 버전 API. 미수집 세트는 null/unknown, 실제 0과 구분. per-set 목표·목표 초과 cap·반복 시도 포함 규칙은 Android/Backend/DB 합의 |
| D03 | 기존 rep/hold null·0와 플랭크 ms는 FIXED | 해당 없는 값 null, 해당 실적 실제 0 허용 유지. 새 목표/부분 실적에서 null=미수집과 미적용 구분 및 UI 초→ms 변환 검토. 기존 단위를 다시 TBD로 돌리지 않음 |
| D04 | candidate 멱등성은 존재하나 최종 미저장 보장 없음 | 상태 조회+종결 tombstone / 미확정 유지 안. 취소와 저장을 같은 잠금/트랜잭션 경계로 결정해야 late request 차단 가능. 부재 조회·timeout·일반 5xx를 최종 미저장으로 취급 불가 |
| D05 | GOAL_COMPLETED는 로컬 완료; PARTIAL_RECORD_SAVED는 저장 후 로컬 결과; RECORD_DISCARDED는 전송 대상 아님 | 루틴 R04/R35는 부분 실적 보존 요구. CANCELLED 전체를 미저장으로 매핑 불가. 원본 §33 플랭크 부분 저장 미지원과 루틴 부분 캡처 확장은 별도 협의, 기존 Outcome enum 임의 재사용 금지 |
| D06 | 단일 durationMs는 pause/세트 휴식/종료 확인 포함; R31은 루틴 중단 제외 | 활성 구간 누적 + pause interval 후보. 앱 강제 종료/오프라인 중단 시각을 서버가 즉시 알 수 없음. 마지막 durable checkpoint·재접속 보고와 신뢰/오차 정책 합의. ended-start 또는 개별 duration 합산으로 대체 금지 |
| D07 | 정상 기기 전환에서 서버는 offline 미전송 큐 존재를 즉시 알 수 없음 | 기존 기기 생성 동결 → 큐 drain → 최종 event watermark ack → handoff 승인 후보. 단순 서버 lastUpdated/접속 부재/새 기기 빈 큐로 동기화 완료 추정 불가 |
| D08 | 강제 복구 후 오래된 요청 차단은 JWT만으로 불가 | 실행 권한 세대+버전/동등한 fencing 후보. 검증·진행 변경·record 연결을 원자 처리. 오래된 요청의 재응답(과거 결과 조회만 허용 여부)·오류코드·충돌 보관은 공동 결정 |
| D09 | DBMS·버전·driver/profile·JSON·키·제약·migration 미정 | 공통 JPA 우선, 연결 profile 분리. 아래 비교 및 DB 담당 제안 후 팀 결정. 두 DB 연결 준비와 운영 지원/검증은 별도 |
| D10 | API 문서 §9/10/11/24/27/38에 TBD/PROVISIONAL, §44에는 실제 구현 관측 | 승인 상태와 구현의 차이이며 곧바로 계약 위반은 아님. 기존 위임 Long ID/페이지/후보 구현을 되돌리거나 재승인 차단하지 않음. 공동 FIXED 승격은 별도 검토 |

과거 Master §15/21/36의 Android 통신·Adapter·기록 저장 부재 설명과 현재 A-M/P/R은 **문서와 코드 불일치(과거 현황)**다. workout-record-pending-decisions의 A-01/V-02도 과거 기록으로서 정상 완료 후보 생성·연결이 현재 존재함을 이 보고서에서 정정한다. 공식 API 계약 문서는 이를 이미 §44에서 구분한다. R30과 현재 canLogout 제한, R04/R35와 폐기·부분 저장 경계는 **기존 계약 변경 협의 필요**이며 이번 조사에서 코드를 맞추지 않는다.

## 6. DB 차이 조사 — 선정안 아님

현재 JSON payload는 `@Lob String`이며 native JSON 타입을 이미 사용한다고 표현하지 않는다. 공통 JPA Controller/Service/Entity 한 벌을 유지하고, 향후 MySQL/PostgreSQL driver 및 연결 profile만 분리 준비하는 방향이다. DB별 Entity 복제는 하지 않는다. PostgreSQL driver 추가나 설정 변경도 이번에는 수행하지 않았다.

아래는 공식 MySQL 8.4/PostgreSQL 18 문서를 참고한 비교이며 목표 버전 선정이 아니다(조사일 2026-11-09). 실제 Hibernate 매핑/SQL/잠금 효과는 선정 버전에서 검증해야 한다.

| 항목 | MySQL 후보 | PostgreSQL 후보 | 공동 설계·후속 검증 |
|---|---|---|---|
| JSON | native JSON, 스칼라 추출 generated column index 등 | json/jsonb, jsonb 인덱스 | 기존 LOB 매핑 이식성, null/빈 배열/순서 보존, DTO 동등성. 세트·집계 필드 정규화와 불변 JSON 혼합 후보. JSON 직렬화 문자열 자체를 멱등 동등성으로 단정하지 않음 |
| ID | AUTO_INCREMENT | sequence 기반 IDENTITY | 기존 Long 숫자 recordId 유지. 새 execution/item/event는 Long/UUID API 분리 후보. ID 연속성·정렬을 명령 순서로 쓰지 않음 |
| 제약·활성 하나 | unique/FK/CHECK 설계 및 버전별 DDL 확인 | unique/FK/CHECK, 부분 unique index 가능 | 공통안은 user당 단일 active-slot 행과 원자 갱신 후보. 상태 조건 unique를 두 DB에 같은 DDL로 가정하지 않음. nullable key·collation/candidate 대소문자·이메일 unique 확인 |
| 잠금 | InnoDB FOR UPDATE, 격리 수준·index에 따른 경합 | row FOR UPDATE·deadlock 처리 | 기존 user lock → 실행 lock 순서 통일 후보. optimistic revision vs pessimistic lock 비교. 동시 시작/삭제/복구/세트 저장을 다중 연결·서버에서 재현 |
| 시간 | Instant 매핑·session timezone/precision 확인 필요 | timestamptz는 원래 zone 이름 보존용 아님 | 원본 UTC + 별도 IANA zone 후보. 날짜 필터를 Java에서 UTC 범위로 변환하면 DB 날짜 함수 의존 감소(설계 추론) |
| migration | 다수 DDL implicit commit, DDL rollback 전제 불가 | transaction block 사용, 명령별 예외 별도 확인 | Flyway/Liquibase/기타 TBD. baseline→upgrade→실패 복구·백업·재시작 보존을 DB별 검증. ddl-auto=update는 운영 migration 아님 |

공식 근거: [MySQL JSON](https://dev.mysql.com/doc/refman/8.4/en/json.html), [AUTO_INCREMENT](https://dev.mysql.com/doc/refman/8.4/en/example-auto-increment.html), [locking reads](https://dev.mysql.com/doc/refman/8.4/en/innodb-locking-reads.html), [CREATE TABLE](https://dev.mysql.com/doc/refman/8.4/en/create-table.html), [implicit commit](https://dev.mysql.com/doc/refman/8.4/en/implicit-commit.html); [PostgreSQL JSON](https://www.postgresql.org/docs/18/datatype-json.html), [identity](https://www.postgresql.org/docs/18/ddl-identity-columns.html), [indexes](https://www.postgresql.org/docs/18/sql-createindex.html), [unique/null](https://www.postgresql.org/docs/18/indexes-unique.html), [locking](https://www.postgresql.org/docs/18/explicit-locking.html), [time types](https://www.postgresql.org/docs/18/datatype-datetime.html), [transaction block](https://www.postgresql.org/docs/18/sql-begin.html). 단일 DB 우열·최종 버전·동시 운영 지원은 결정하지 않았다.

연결 준비 완료는 driver/profile/환경변수 설명·연결 smoke의 개별 증거가 있어야 한다. 실제 지원 완료는 선정 DB의 migration/회귀/동시성/재시작 보존/장애 복구 검증이 필요하다. 두 DB 모두 운영 지원은 이번 단계 필수가 아니다.

## 7. 이번 기존 Backend 테스트

실행 디렉터리: `backend/`, Linux/WSL 환경, OpenJDK `21.0.12.1`, Gradle Wrapper `9.7.1`, Spring Boot `4.1.1`. 별도 test resources/profile 없이 현재 기본 H2 인메모리 설정 사용. 실행에 필요한 환경변수만 명령 단위로 지정했고 설정/의존성/애플리케이션 코드는 변경하지 않았다.

| 명령·시도 | 결과 | 판정 |
|---|---|---|
| `./gradlew test --rerun-tasks --console=plain` | exit 1, JAVA_HOME=`/mnt/d/tools/jdk-21.0.2` 유효하지 않음 | 환경 문제, 테스트 실행 전 실패 |
| `env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./gradlew test --rerun-tasks --console=plain` (sandbox) | exit 1, Gradle wrapper zip lock 파일 읽기 전용 | 환경 권한 문제, 테스트 실행 전 실패 |
| 동일 JAVA_HOME 명령 (승인 후) | exit 0, BUILD SUCCESSFUL in 1m43s, 4 actionable tasks 모두 실행 | 기존 테스트 전체, 필터/제외 없음 |

이번 생성 XML 직접 집계: **14 suites / 109 tests / failures 0 / errors 0 / skipped 0**. suite timestamp 범위 `2026-11-09T11:17:41.574Z`~`11:18:56.981Z`(KST 20:17~20:18), 종료 로그 20:19:03 KST. 결과 위치: `backend/build/test-results/test/TEST-*.xml`, HTML `backend/build/reports/tests/test/index.html`. 과거 보고서 수치를 재사용하지 않았다.

Auth 12, 기록 DTO 14/통합 11/MVC 10, PasswordPolicy 22/UserEntity 2/UserIntegration 14, 그 외 context/auditing/transaction/error/JWT/security 24개다. 기록 통합 테스트는 동시 4요청의 한 recordId, 응답을 무시한 뒤 재시도, payload 충돌, owner 격리·탈퇴·validation·페이지 정렬·외부 rollback을 검증한다. 실제 네트워크 장애 주입이나 여러 서버 프로세스 테스트는 아니다.

실행 중 deprecated API 컴파일 안내와 JVM CDS 경고가 있었으나 테스트 실패는 없었다. `test --rerun-tasks`로 main/test 컴파일과 테스트는 수행했다. 별도 `build`/`bootJar`/실서버 실행은 하지 않았다. **MySQL/PostgreSQL 연결·migration·재시작 보존·다중 서버 잠금·루틴 동기화·Android 단위/기기/HTTPS E2E는 미검증**이다. Emulator/Device 확인 없음. H2 성공을 두 영속 DB 지원 완료로 표현하지 않는다.

## 8. 변경 범위와 후속 판단

작성 대상은 이 문서와 API 제안·개발 계획 3개뿐이다. 공식 api-contract, 기존 보고서, Backend/Android 코드, DB 설정, migration, dependency 변경 없음. 공통 계약 **변경 없음(제안만 있음)**. Build/Test 실행 산출물은 ignored 디렉터리이며 제품 변경이 아니다.

Backend가 곧바로 할 수 있는 후속 범위는 기존 API 회귀 유지·누락 사례 검토·계약 fixture 준비다. 새 날짜/상세 기능 구현은 D01~D03, 실행 기반은 D02/D05~D09 합의가 필요하다. 역할별 확인 질문과 검증 가능한 PR 선행 관계는 [개발 계획](backend-implementation-plan.md)에 있다. 이 보고 완료 후 구현 단계로 자동 진행하지 않는다.
