> 2026-11-16 통합본: 기본 DB는 PostgreSQL, 마이그레이션은 Flyway, 로컬 메일은 Mailpit입니다. 최신 실행 방법과 추가 계약은 [통합 안내](integration-guide.ko.md)를 참고하세요. 아래의 이전 H2 기본값·DBMS TBD 설명은 과거 상태입니다.

# 현재 구현 현황

> 2026-11-17 후속 UI 수정: 종료 화면 상단을 앱 배경색으로 통일하고 카메라 도구 모음을 영상 밖으로 옮겼다. 일반 세로 화면의 카메라 높이를 남은 공간에 맞추고 하단 조작 영역을 확보한다. JVM 테스트 641개 및 APK 빌드를 통과했으며 실기기 배치는 확인 전이다. [변경·검증](live-layout-fixes-2026-11-17.ko.md).

> 2026-11-17 기기 사용 피드백 반영: 이메일 화면 문구, 숫자 생년월일, 신체 정보·기본 목표·앱 설정, 준비 카운트다운·추적 복구, 카메라 선택·기기별 조절, AI 코치 기록 선택을 구현했다. Android JVM 테스트 639개 통과, 설치·instrumentation APK 빌드 성공. 새 APK의 실제 S10 음성·카메라 검증과 instrumentation 실행은 아직 하지 않았다. [변경 범위·사용법·검증 한계](device-feedback-fixes-2026-11-17.ko.md).

- 전체 현황 최초 확인: 2026-11-09 (Asia/Seoul). 루틴 Domain/서버 현황 보충: 2026-11-11.
- Android 병합 기준은 `main` / `973b05e`다. 미병합 작업과 과거 검증은 해당 절에서 기준을 표시한다.
- 소스 코드로 구현을 확인했으며 문서의 목표 구조만으로 완료를 판정하지 않았다.
- 사용자 소유 미추적 TTS 환경 진단 파일은 보존하고 내용 열람·수정·실행하지 않았다.

## 상태의 의미

| 상태 | 의미 |
|---|---|
| IMPLEMENTED | 현재 코드에 구현 존재 |
| PARTIAL | 일부 연결/요구만 구현 |
| PLANNED | 구현 계획, 현재 기능 없음 |
| DECIDED | 제품 정책 확정, 구현/검증과 별도 |
| TBD | 설계·기술·계약 결정 필요 |
| DEFERRED | 범위에 포함하되 후속 단계 |
| VERIFIED | 명시된 범위의 실행 증거 있음 |

API 문서의 FIXED/PROVISIONAL/TBD와 별개다. 아래 코드/테스트 링크는 구현 근거이며, 실기기 정확도 인증을 의미하지 않는다.

## Android

| 기능 | 구현 상태 | 코드/테스트 근거와 경계 |
|---|---|---|
| CameraX·MediaPipe·PoseFrame·Overlay | IMPLEMENTED | [camera](../android/app/src/main/java/com/scare/app/camera/), [pose](../android/app/src/main/java/com/scare/app/pose/). 입력 시 token, 결과 timestamp 연결, 누락 입력 용량 제한. 실제 기기 성능·정확도는 별도 검증 |
| 네 운동 분석기 | IMPLEMENTED | [analysis](../android/app/src/main/java/com/scare/app/analysis/), [분석 테스트](../android/app/src/test/java/com/scare/app/analysis/). threshold는 최종 정확도 보증값 아님 |
| 반복 운동 목표·세트·세션 | IMPLEMENTED | [session](../android/app/src/main/java/com/scare/app/session/), [WorkoutSessionRuntime](../android/app/src/main/java/com/scare/app/presentation/exercise/session/WorkoutSessionRuntime.kt). 수동 다음 세트·준비 TOP·누적값 분리·시간 관리 |
| 플랭크 목표 유지 시간·세트·정상 완료 | IMPLEMENTED | [PlankHoldRuntime](../android/app/src/main/java/com/scare/app/presentation/exercise/plank/PlankHoldRuntime.kt), [PlankGoalRuntimeTest](../android/app/src/test/java/com/scare/app/presentation/exercise/plank/PlankGoalRuntimeTest.kt). raw lifetime이 아닌 accepted hold; Custom 수치 적용은 보류 |
| Home/선택/설명/목표/Live/Result/My | IMPLEMENTED | [ExerciseApp](../android/app/src/main/java/com/scare/app/ui/exercise/ExerciseApp.kt), [navigation](../android/app/src/main/java/com/scare/app/presentation/navigation/). 비활성/후속 메뉴를 실제 서비스로 간주하지 않음 |
| 가입·로그인·로그아웃·비밀번호 변경·탈퇴 | IMPLEMENTED | [auth presentation](../android/app/src/main/java/com/scare/app/presentation/auth/), [auth tests](../android/app/src/test/java/com/scare/app/auth/). 서버 응답 불명확과 성공 구분, 오래된 응답의 계정 경계 보호 |
| 인증 복원·자동 refresh | TBD (미구현) | [InMemoryAuthSession](../android/app/src/main/java/com/scare/app/data/auth/InMemoryAuthSession.kt)은 메모리 세션. 프로세스 종료 후 복원/디스크 토큰 저장 없음 |
| My Profile GET/PATCH | IMPLEMENTED | [MyProfileViewModel](../android/app/src/main/java/com/scare/app/presentation/my/MyProfileViewModel.kt), [UserApi](../android/app/src/main/java/com/scare/app/data/remote/UserApi.kt). 편집/확정 상태와 인증 문맥 분리 |
| 정상 완료 운동 기록 POST | IMPLEMENTED | [CompletedRecordPersistence](../android/app/src/main/java/com/scare/app/presentation/records/CompletedRecordPersistence.kt), [ExerciseRecordRepository](../android/app/src/main/java/com/scare/app/data/repository/ExerciseRecordRepository.kt). candidate identity 유지; 영구 오프라인 보관 아님 |
| Live 중도 저장·결과 불명확 복구 | PARTIAL | [WorkoutRecordSaveAdapter](../android/app/src/main/java/com/scare/app/presentation/exercise/session/WorkoutRecordSaveAdapter.kt) 경계 존재. [LiveExerciseDisplay](../android/app/src/main/java/com/scare/app/ui/exercise/live/LiveExerciseDisplay.kt)의 SAVE_AND_EXIT는 비활성. 409/미확정 결과를 저장 성공으로 위장하지 않음 |
| Records 목록/상세 GET·달력 | IMPLEMENTED | [RecordsViewModel](../android/app/src/main/java/com/scare/app/presentation/records/RecordsViewModel.kt), [ConnectedRecordsRootScreen](../android/app/src/main/java/com/scare/app/ui/records/ConnectedRecordsRootScreen.kt). 모든 페이지 수집·중복 검사 후 기기 시간대로 날짜 표시; 상세 GET 별도 호출 |
| 월간/주간 통계 서비스 | PARTIAL | 달력의 기록 수 등은 전체 조회 데이터의 클라이언트 집계. [서버 매핑](../android/app/src/main/java/com/scare/app/presentation/records/ServerRecordMapper.kt)은 없는 세트/정상 비율을 만들지 않음. Weekly UI/fixture 존재와 실제 분석 서비스는 별개; production 주간 진입 비활성 |
| 한국어 TTS·기기 ON/OFF | IMPLEMENTED | [LiveSpeech](../android/app/src/main/java/com/scare/app/ui/exercise/live/LiveSpeech.kt), [settings](../android/app/src/main/java/com/scare/app/data/settings/). default ON, SharedPreferences, MEASURING/TRACKING/전경에서 새 증거만 사용. 실제 청취 미검증 |
| 운동 루틴 | PARTIAL | main `973b05e`에서 개인 루틴·공개 템플릿의 목록·상세 GET 연결. 두 목록의 오류와 재시도는 독립 처리한다. 루틴 편집 초안과 읽기 전용 실행 상태 화면이 있으며, 저장·복사·삭제·실제 운동 실행·영속 동기화는 후속이다. [조회 연동 PR #60](https://github.com/IK-DWI/S-care/pull/60) |

### Android 로컬 작업 — 자세 측정값 추출

`codex/exercise-pose-measurements` 작업 브랜치에서 스쿼트·런지·푸시업의 세트·반복별 각도와 플랭크 세트별 각도 범위를 수집한다. 결과 화면에서 측정값을 확인할 수 있으며, 저장 스냅샷에서 운동 세션당 JSON 하나를 만든다. 현재 JSON은 Android 내부에서 생성된다. 서버 전송은 아직 연결되지 않았다.

운동별 수집 항목, 누락 표현과 JSON 예시는 팀 내부 인수인계 자료에 정리했다.

## Backend 및 데이터

| 기능 | 구현 상태 | 근거/범위 |
|---|---|---|
| 이메일 코드·가입·로그인·재발급·로그아웃 | IMPLEMENTED | [AuthController](../backend/src/main/java/com/scare/backend/domain/auth/AuthController.java), [AuthService](../backend/src/main/java/com/scare/backend/domain/auth/AuthService.java). 실제 이메일 발송 대신 개발 로그, rate limit 미구현 |
| User GET/PATCH·비밀번호 변경·탈퇴 | IMPLEMENTED | [UserController](../backend/src/main/java/com/scare/backend/domain/user/UserController.java), [UserService](../backend/src/main/java/com/scare/backend/domain/user/UserService.java). 탈퇴는 WITHDRAWN+Refresh Token 삭제, 사용자/운동 기록 물리 삭제 아님 |
| 기록 POST/GET 목록/상세 | IMPLEMENTED | [ExerciseRecordController](../backend/src/main/java/com/scare/backend/domain/exerciserecord/ExerciseRecordController.java), [Service](../backend/src/main/java/com/scare/backend/domain/exerciserecord/ExerciseRecordService.java). owner 검사, Long ID, 페이지 조회 |
| candidate 중복 방지 | IMPLEMENTED | [ExerciseRecordEntity](../backend/src/main/java/com/scare/backend/domain/exerciserecord/ExerciseRecordEntity.java): owner+candidate unique. Service의 사용자 쓰기 lock·payload 비교, 다른 payload 409. header 누락 시 임의 UUID 생성이므로 안전한 재시도 키 아님 |
| 날짜 필터·월간 통계·세트 상세·종료 사유 | IMPLEMENTED (서버 코드 관측) | 최신 main 8867bb3의 ExerciseRecordController/DTO/SessionDetailsValidator에 존재. Android의 기존 GET/POST를 이번에 확장하지 않음. 신규 Backend 테스트는 이번 작업에서 재실행하지 않음 |
| 루틴 CRUD/실행/진행 API | PARTIAL | 최신 main의 routine/routineexecution Domain·Controller·Service 존재. 재개 시 새 attempt, command receipt/revision/authority 검사. 다중 기기 전환/강제 복구·공동 계약 승인과 전체 요구 충족은 별개 |
| 기본 DB | IMPLEMENTED | [application.properties](../backend/src/main/resources/application.properties)의 default=h2와 [application-h2.properties](../backend/src/main/resources/application-h2.properties): `jdbc:h2:mem:testdb`, H2Dialect, ddl-auto=update. 기본 서버 프로세스 종료 후 보존 보장 없음 |
| 영속 DBMS·Migration | TBD | [build.gradle.kts](../backend/build.gradle.kts)에 H2/MySQL driver가 함께 존재. 과거 MySQL 구축 이력은 유지하되 최종 DBMS 선정 아님 |
| AI Coach/Premium/결제 | DEFERRED / TBD | 제품 범위에 포함. 생성형 코칭 API·권한/결제 연동 코드 없음. 기존 Android TTS와 구분 |

## 검증 증거

| Android 작업 | 검증 당시 결과 | 확인이 남은 범위 |
|---|---|---|
| 루틴 조회 연동, PR #60 | JVM 571개 통과, Debug 빌드 성공 | 실제 서버 HTTPS 통합·Compose 기기 확인 |
| 자세 측정 JSON, 로컬 작업 브랜치 | JVM 576개 통과, 실패·오류·건너뜀 0개, Debug 빌드 성공 | 실제 카메라 측정·서버 전송 |

이번 문서 작업에서 `72382a5` 기준으로 실제 실행:

| 명령 | 결과 |
|---|---|
| Android `gradlew.bat :app:testDebugUnitTest` | VERIFIED: 506개, 실패 0·오류 0·건너뜀 0 |
| Backend `gradlew.bat test` | VERIFIED: 109개, 실패 0·오류 0·건너뜀 0 |

기존 TTS 작업의 JVM 506개·명시적 Android 29개 및 한국어 native 시작/완료 콜백 통과는 **이전 실행 보고**이다.
이번에는 AndroidTest·Debug APK 빌드·실제 서버 HTTPS E2E·실기기 자세 정확도·TTS 청취를 다시 실행하지 않았다.
H2 테스트는 영속 DB·다중 서버 운영·기기 전환 검증이 아니다.
품질 목표(피드백 500ms 이하, 5분 분석 무충돌, 비밀번호 평문 저장 0%, 앱–서버 HTTPS 100%)는 달성 증거와 구분한다.

## 오래된 문서와 확정 요구사항의 차이

README/AGENTS의 prototype 한정 설명과 미완료 체크리스트는 현재 분석·세션·UI·연동 코드로 정정한다.
PR 2 보고서의 UI 연결 전·Plank 제외는 당시 PR 범위이며 지금의 제품 전체 상태가 아니다.
API의 구현 관측값은 공동 계약 승인 상태와 분리하고 기존 ADR 번호/상태를 유지한다.

| 미해소 항목 | 현재 코드 | 확정 요구/후속 조치 |
|---|---|---|
| R30 루틴 중 로그아웃 | AppNavigationViewModel.canLogout는 active Session/Result/저장 대기 이탈 차단 | 향후 루틴 일시 중단·계정별 보관·권한 확인 계약 필요. 현재 개별 세션 정책 변경 안 함 |
| R19~R21 체크포인트·오프라인 보관 | Android Session/완료 후보는 메모리이고 자동 영구 보관/백그라운드 재시도 없음. 서버에는 진행 체크포인트 명령 존재 | 루틴 진행 저장·로컬 내구성·재시도 원자성 설계 필요 |
| R04/R35 부분 수행 기록 | Live 저장 비활성. 서버에는 세트/종료 사유 및 루틴 항목 명령이 추가되었으나 Android 실제 연결 없음 | 공동 계약 검토·Android 연결 필요. 완료 기록을 부분 수행 기록으로 위장하지 않음 |
| 보안·개인정보 운영 준비 | 개발 이메일 코드 로그·개발 JWT fallback 설정·논리 탈퇴 | 운영 Secret/메일 발송·로그 정책·삭제/보존·탈퇴 토큰 접근 범위 검토. 이번에 보안 코드 변경 안 함 |

[역할별 로드맵](development-roadmap.md)에서 선행 계약과 우선순위를 확인한다.


## 2026-11-11 — Android 루틴 Domain 1단계

기준 main `8867bb3`, 작업 브랜치 `feature/android-routine-domain`. 앞 절의 2026-11-09 전체 검증과 별도다.

- IMPLEMENTED: 기본 템플릿·개인 정의/복사 출처, 반복/플랭크 목표 재사용, 서버 실행 스냅샷·항목/attempt·세트·시간 구간 모델.
- IMPLEMENTED: R34/R35 진행률·달성률, 현재/다음 항목·휴식 설정·명시적 시작/종료 조건, 잘못된 순서·중복/지연 응답 거부.
- IMPLEMENTED: 요청 전 상태 검증과 대기/결과 불명확/거절 보관. `submit`은 확정 상태를 바꾸지 않고 `acceptReceipt`만 일치하는 서버 상태를 반영한다.
- IMPLEMENTED: 권한 조회는 최신 로컬 check handle과 executionId/revision/authorityVersion 일치가 필요하다. 서버 조회 상태만 attach한 경우 운동 재개/Runtime 생성으로 취급하지 않는다.
- IMPLEMENTED: [RoutineSessionReports](../android/app/src/main/java/com/scare/app/presentation/exercise/session/RoutineSessionReports.kt)는 기존 반복 outcome/Plank outcome의 인정 실적을 순수 보고 값으로 변환한다. 폐기 기록은 보내지 않는다.
- 미구현: Compose 연결·실제 HTTP/DTO 매핑·TimeReport 생성·루틴 기록 저장·오프라인 보관/자동 재시도·계정 복원·다중 기기. 수동 E2E는 후속 통합 단계에 위임한다.

### Backend와의 관측 차이 및 다음 연결 경계

현재 RoutineProgress의 체크포인트/최종 검증은 COMPLETED 세트의 실적을 목표 **이상**으로 허용한다.
기존 Android 세션은 목표에서 cap한다. 새 Domain은 서버에서 받은 초과 실적을 잘라내지 않고 `hasOverTargetSets`로 표시하며,
로컬 체크포인트/보고 생성에는 cap을 요구한다. 이는 서버 정책 수정/공동 승인 변경이 아니며 후속 계약 검토 항목이다.

서버 SUSPEND는 진행 중 attempt를 기록으로 닫고, 미달 항목은 IN_PROGRESS로 유지한다.
RESUME은 이를 기존 attempt/세트 중간으로 복원하지 않는다. 새 START_ITEM과 새 attemptId가 필요하다(R11).
ABORT는 이미 저장한 attempt를 보존하면서 진행 중 미달 항목을 PARTIAL로 처리한다.

루틴 COMPLETE/PARTIAL/SUSPEND/ABORT 명령은 서버에서 개별 기록을 만들 수 있다.
향후 기존 standalone Result POST와 루틴 명령을 동시에 전송하지 않도록 저장 소유권을 정해야 한다.
새 Domain은 통신·토큰·X-Execution-Key를 소유하지 않는다. 미래 Repository는 계정별 소유권과 인증 문맥,
TimeReport 및 외부 records/nextAction/phase DTO 검증을 별도로 구현해야 한다.
기존 Live SAVE_AND_EXIT는 비활성 그대로이며, Plank 부분 보고는 표현만 가능하고 현재 Live에 연결하지 않는다.


### 이번 단계 검증

별도 깨끗한 Worktree에서 `gradlew.bat :app:testDebugUnitTest :app:assembleDebug` 실행 성공.
JVM **552개(기존 506 + 루틴 신규 46), 실패 0 / 오류 0 / 건너뜀 0**.
신규는 RoutineModelsTest 19, RoutineExecutionTrackerTest 20, RoutineSessionReportTest 7이며 Fixture가 서버 응답 예시를 명시적으로 제공한다.
이는 실제 API 영수증 수신이나 서버 저장 성공의 증거가 아니다.
카메라 가이드의 별도 미커밋 변경/테스트는 이 Worktree에 포함하지 않았다.
Compose/카메라/실제 서버 E2E 및 Backend 테스트는 이번 단계에 실행하지 않았고 후속 통합에서 진행한다.


## Android 루틴 Compose UI 1단계 (이력, 기준 main `1c98ad8`)

이 절은 조회 연동 전의 작업 이력이다. 최신 목록·상세 조회 상태는 [Android 현황](#android)을 확인한다.

홈 내부의 루틴 화면은 공통 Navigation 목적지나 운동 Session을 추가하지 않는다.
목록의 조회 상태, 기본/개인 상세, 생성·편집·복사 초안, 읽기 전용 실행 상태 화면을 제공한다.
초안의 화면 내부 편집·확인·취소는 동작하지만 저장/복사/삭제/실행 성공을 만들지 않는다.
초안은 현재 화면 수명 동안 유지하고, Activity/프로세스 재생성 이후 복원은 이번 범위가 아니다.

기존 Routine 목표/스냅샷/진행률·달성률을 재사용한다.
루틴 조회 이후 남은 작업은 [개발 로드맵](development-roadmap.md)을 따른다.
