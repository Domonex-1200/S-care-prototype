# PR 2 — Analyzer / Session / ViewModel 연결

> 역사 기록: 아래는 PR 2 당시 범위다. 현재 네 운동 UI/카메라 연결·플랭크 세션·Records/Auth 연결 상태는
> [현재 구현 현황](current-implementation-status.md)을 따른다. 아래의 “연결 직전/아직 연결하지 않음/플랭크 제외”는 현재 미구현 판정이 아니다.

## 변경 범위 분리

- PR 1은 독립 커밋 `947fc9bdc80b04319afc4d89658285d62dc9ce89`로 분리된 세션 관리 기반이다.
  `session/` 소스 8개, 테스트·Fixture 5개, architecture.md §57 및 decision-log.md의 PR 1 보충을 포함한다.
  TOP 증거 독립 검증과 저장 실패 복귀→최종 완료 / 폐기 후 지연 충돌 테스트도 PR 1의 책임이다.
- PR 2는 PR 1 커밋에 의존하며, Analyzer·비동기 입력 출처·ViewModel 연동 변경만 별도로 포함한다.
- PR 2 신규: `presentation/exercise/session/`의 Binding, Runtime, UserEvent;
  `pose/PoseInputTracker.kt`; 관련 JVM 테스트와 본 문서.
- PR 2 수정: FrameAnalyzer, PoseLandmarkerHelper, CameraPreview,
  SquatExerciseViewModel, SquatExerciseUiState. 사용자 소유 ViewModel 빈 줄 삭제는 PR 2 변경에 포함하지 않는다.
- 기존 Analyzer / threshold / PoseFrame / 공통 분석·세션 모델 / Gradle / API 변경 없음.

## 실행 흐름과 소유권

입력 메타데이터, 늦은 콜백 차단, 운동별 TOP 증거와 준비 정책은 [아키텍처의 Runtime 소유권](architecture.md#카메라-입력-출처와-runtime-소유권) 및 [운동별 TOP 준비](architecture.md#운동별-top-준비)를 따른다.

## ViewModel 및 Camera 연결 직전 경계

SquatExerciseViewModel.configureSession은 목표·시계·품질·threshold를 받아 전용 Runtime을 만든다.
capturePoseInput / onSourcedPoseFrame을 CameraPreview의 선택적 두 hook에 연결할 수 있다.
기존 호출자는 hook 없이 기존 Preview / Overlay / onPoseFrame 동작을 유지한다.
설정된 세션에는 출처 없는 onPoseFrame을 사용하지 않는다.
MainActivity / CameraPreviewScreen에는 아직 세션 설정이나 UI 이벤트를 연결하지 않는다.
새 운동 화면·버튼·Navigation은 추가하지 않는다.

WorkoutUserEvent에는 시작, 정지, 재개, 종료 요청·취소, 저장 선택, 폐기 확인·취소,
다음 세트, 실패 후 재시도·운동 복귀만 포함한다. 서버 저장 결과는 별도 acceptSaveResult 입력이다.
실제 Backend 확인 없이 성공 / 최종 미저장을 UI 이벤트로 만들지 않는다.
refreshSessionState는 미래 UI의 시간 표시 갱신을 위한 스냅샷 조회이며 Timer를 만들지 않는다.

## 검증 한계와 다음 작업

JVM에서 실제 Analyzer 시퀀스, 메타데이터 보존, 지연·역순·이전 세션 결과,
ViewModel 종료·이벤트·저장 결과 경계를 검증한다.
실제 카메라, MediaPipe LIVE_STREAM, 미리보기·Overlay의 시각적 보존은 기기 Smoke Test 대상이다.
UI 연결 시 실제 Android SessionClock을 주입하고 hook과 이벤트, 시간 갱신을 연결해야 한다.
Backend 중복 방지·결과 조회·영구 보존·플랭크·점수는 구현하지 않는다.
