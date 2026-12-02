# S-care Decision Log

> 2026-11-19 사용자 요청: 개인 운동 루틴 기능을 개발 범위에서 제외한다. 앱과 서버의 루틴 구현 및 전용 테스트를 제거하고 기존 DB 이력과 데이터는 보관한다. 자세 참고 점수는 기존 `pilot-1` 기준을 화면에 명시해 표시한다. 자동 세트 시작은 기기에 저장하는 선택 사항으로 기본값은 꺼짐이다. [업그레이드 안내](prototype-upgrade-2026-11-19.ko.md).

이 문서는 S-care 프로젝트에서
팀 전체가 따라야 하며 나중에 변경 비용이 큰 주요 기술 결정을 기록한다.

세부 구현 규칙은 다음 문서에서 관리한다.

```text
Architecture
→ docs/architecture.md

Coding / Test Convention
→ docs/development-guidelines.md

Git Collaboration
→ docs/git-workflow.md

Android ↔ Backend Contract
→ docs/api-contract.md
```

단순한 구현 아이디어, Class 이름, 함수 분리 방식,
Threshold 숫자 등은 원칙적으로 ADR로 기록하지 않는다.

---

# 1. ADR Status

각 Decision은 다음 상태 중 하나를 사용한다.

```text
ACCEPTED
→ 현재 팀 공통 결정

PROPOSED
→ 방향은 제안되었으나 최종 확정 전

TBD
→ 아직 결정하지 않음

SUPERSEDED
→ 새로운 Decision으로 대체됨
```

---

# 2. ADR 변경 원칙

기존 `ACCEPTED` Decision을 변경할 때
과거 결정을 조용히 덮어쓰지 않는다.

중요한 Architecture 변경이라면:

```text
기존 Decision
→ SUPERSEDED

새 Decision
→ 새 ADR로 추가
```

방식을 사용한다.

단순 문구 정정이나 설명 보완은
새 ADR 없이 기존 설명을 수정할 수 있다.

---

# ADR-001 — Android Platform

Date:

```text
2026-09-27
```

Status:

```text
ACCEPTED
```

## Decision

S-care Android Application은 다음 기술을 사용한다.

```text
Language
→ Kotlin

UI
→ Jetpack Compose

Minimum SDK
→ API 24
```

## Reason

현재 프로젝트가 Kotlin + Compose 기반으로 생성되어 있으며,
팀 개발의 공통 Android 기술 스택으로 사용한다.

## Impact

모든 Android 기능은 이 환경을 기준으로 개발한다.

---

# ADR-002 — Camera Framework

Date:

```text
2026-09-27
```

Status:

```text
ACCEPTED
```

## Decision

Android Camera 기능은:

```text
CameraX
```

를 사용한다.

## Reason

현재 Preview와 ImageAnalysis 연동이 이미 구현 및 검증되어 있다.

## Impact

운동 분석용 Frame 입력도 CameraX ImageAnalysis를 기준으로 한다.

---

# ADR-003 — Pose Estimation Framework

Date:

```text
2026-09-27
```

Status:

```text
ACCEPTED
```

## Decision

Pose Landmark 검출은:

```text
MediaPipe Pose Landmarker
```

를 사용한다.

현재 Model:

```text
pose_landmarker_lite.task
```

## Reason

현재 Android Prototype에서
33 Landmark 검출과 Overlay 동작이 검증되어 있다.

## Impact

Pose 분석 기반은 MediaPipe를 사용하지만,
운동 Analyzer가 MediaPipe 타입에 직접 의존하지 않도록 한다.

---

# ADR-004 — Pose Analysis Location

Date:

```text
2026-09-27
```

Status:

```text
ACCEPTED
```

## Decision

운동 자세 분석은:

```text
Android Device 내부
```

에서 수행한다.

Backend에서 실시간 Pose 분석을 수행하지 않는다.

## Reason

실시간 피드백을 제공하고
영상 전송 및 서버 처리 부담을 줄이기 위함이다.

## Impact

다음 기능은 Android에서 수행한다.

```text
Pose Detection

Joint / Position Metric

Exercise Phase

Repetition Count

Hold Duration

Realtime Feedback

Session Summary 생성
```

---

# ADR-005 — Video / Raw Pose Data Policy

Date:

```text
2026-09-27
```

Status:

```text
ACCEPTED
```

## Decision

다음 데이터를 Backend에 지속적으로 전송하거나 저장하지 않는다.

```text
운동 Video

Camera Raw Frame

Camera Image Sequence

Raw MediaPipe Landmark Sequence

PoseFrame Sequence
```

운동 종료 후 필요한 Session Summary만 저장한다.

## Reason

프로젝트 요구사항, 개인정보 부담,
네트워크 비용 및 Architecture 단순화를 고려한다.

## Impact

Backend API는 실시간 Pose Stream을 받지 않는다.

---

# ADR-006 — MediaPipe Boundary and PoseFrame

Date:

```text
2026-09-27
```

Status:

```text
ACCEPTED
```

## Decision

MediaPipe 결과를 운동 Analyzer에 직접 전달하지 않는다.

다음 Adapter 구조를 사용한다.

```text
MediaPipe
    ↓
PoseFrameMapper
    ↓
PoseFrame
    ↓
ExerciseAnalyzer
```

## Reason

운동 판정 코드가 특정 외부 Library 구현에 직접 묶이지 않도록 하기 위함이다.

## Impact

다음 타입은 가능한 한 Pose Layer에 제한한다.

```text
PoseLandmarkerResult

NormalizedLandmark

MPImage
```

운동 Analyzer의 입력은 `PoseFrame`을 사용한다.

---

# ADR-007 — Canonical Pose Coordinate

Date:

```text
2026-09-27
```

Status:

```text
ACCEPTED
```

## Decision

운동 Analyzer가 사용하는 Canonical Pose Coordinate는
다음 규칙을 따른다.

```text
Camera rotation 보정 후 MediaPipe에 전달된 이미지 기준

MediaPipe normalized coordinate 사용

x:
왼쪽 → 오른쪽

y:
위 → 아래

Preview FILL_CENTER crop은 분석 좌표에 반영하지 않음

Preview mirroring은 분석 좌표에 반영하지 않음

Crop / Scale / Mirror는 Presentation / Overlay 계층에서 처리
```

초기 운동 분석 기준 Camera는:

```text
Back Camera
```

이다.

## Reason

팀원마다 Camera Preview 좌표와 운동 분석 좌표를
다르게 해석하는 것을 방지하기 위함이다.

## Impact

운동 Analyzer는 Preview Pixel 좌표에 의존하지 않는다.

Front Camera 분석 지원은 별도 Decision이 필요할 수 있다.

---

# ADR-008 — PoseFrame Timestamp

Date:

```text
2026-09-27
```

Status:

```text
ACCEPTED
```

## Decision

`PoseFrame.timestampMs`는:

```text
Monotonic Timestamp
```

를 사용한다.

예:

```text
SystemClock.uptimeMillis()
```

## Reason

운동 분석에서는 실제 시각보다
Frame 순서와 경과 시간이 중요하다.

## Impact

다음 계산에 사용할 수 있다.

```text
Phase Transition

Debounce

Movement Timing

Plank Hold Duration
```

다음과는 별개이다.

```text
startedAt
endedAt
createdAt
```

실제 DateTime은 API에서 UTC / ISO-8601을 사용한다.

---

# ADR-009 — Stateful ExerciseAnalyzer

Date:

```text
2026-09-27
```

Status:

```text
ACCEPTED
```

## Decision

각 운동 Analyzer는:

```text
Session당 하나의 Stateful Instance
```

로 사용한다.

기본 Contract:

```kotlin
interface ExerciseAnalyzer {

    val exerciseType: ExerciseType

    fun analyze(
        frame: PoseFrame
    ): FrameAnalysisResult

    fun reset()
}
```

## Reason

반복 횟수, Phase Transition, Hold Duration은
이전 Frame 상태를 필요로 하기 때문이다.

## Impact

Analyzer는 내부적으로 다음 상태를 가질 수 있다.

```text
currentPhase

previousPhase

repetitionCount

holdDuration

lastTransitionTimestamp
```

동일한 Analyzer Instance를 여러 Thread에서 동시에 호출하는 구조는 사용하지 않는다.

---

# ADR-010 — Frame Result and Session Result Separation

Date:

```text
2026-09-27
```

Status:

```text
ACCEPTED
```

## Decision

실시간 Frame 분석 결과와
운동 종료 Session 결과를 분리한다.

```text
FrameAnalysisResult
```

은 실시간 분석에 사용한다.

```text
ExerciseSessionSummary
```

는 운동 종료 결과에 사용한다.

## Reason

Frame마다 필요한 Phase, Tracking 상태와
최종 Score, 시작/종료 시각 등은 Lifecycle이 다르다.

특히 반복 운동과 Plank를 하나의 Result 의미로
억지로 맞추는 문제를 방지한다.

## Impact

목표 흐름:

```text
PoseFrame
    ↓
ExerciseAnalyzer
    ↓
FrameAnalysisResult
    ↓
UI / Session State
```

운동 종료:

```text
ExerciseSessionSummary
    ↓
ExerciseRecordCreateRequest
    ↓
Backend
```

---

# ADR-011 — Tracking Status and Session Status Separation

Date:

```text
2026-09-27
```

Status:

```text
ACCEPTED
```

## Decision

Pose 입력 상태와 운동 Session Lifecycle 상태를 분리한다.

Pose 입력:

```text
PoseTrackingStatus
```

예:

```text
NO_POSE
LOW_CONFIDENCE
TRACKING
```

Session:

```text
ExerciseSessionStatus
```

예:

```text
IDLE
ACTIVE
COMPLETED
CANCELLED
```

## Reason

`NO_POSE`와 `COMPLETED`는 서로 다른 종류의 상태이므로
하나의 Enum에 섞으면 의미가 불명확해진다.

## Impact

다음 조합이 가능하다.

```text
ExerciseSessionStatus.ACTIVE

+

PoseTrackingStatus.LOW_CONFIDENCE
```

---

# ADR-012 — Exercise-specific Phase

Date:

```text
2026-09-27
```

Status:

```text
ACCEPTED
```

## Decision

운동 Phase는 운동별 Enum으로 분리한다.

```text
SquatPhase

LungePhase

PushUpPhase

PlankPhase
```

필요한 경우 공통 Marker Interface:

```text
ExercisePhase
```

를 사용할 수 있다.

## Reason

Squat의 `BOTTOM`과 Plank의 `HOLDING`처럼
운동마다 State 의미와 전이 규칙이 다르기 때문이다.

## Impact

모든 운동을 하나의 `MovementState` Enum에 넣지 않는다.

---

# ADR-013 — Repetition and Hold Semantics

Date:

```text
2026-09-27
```

Status:

```text
ACCEPTED
```

## Decision

반복 운동:

```text
SQUAT
LUNGE
PUSH_UP
```

은:

```text
repetitionCount = Required
holdDurationMs = null
```

을 사용한다.

Plank는:

```text
repetitionCount = null
holdDurationMs = Required
```

을 사용한다.

## Reason

의미 없는 값을 `0`으로 강제하면
실제 값 0과 “해당 운동에서 사용하지 않는 값”을 구분할 수 없다.

## Impact

Android Domain, API Validation, Backend 저장 모두 동일한 의미를 사용한다.

---

# ADR-014 — Feedback Domain Source

Date:

```text
2026-09-27
```

Status:

```text
ACCEPTED
```

## Decision

운동 Analyzer의 Feedback 기준은:

```text
FeedbackCode
```

로 사용한다.

필요한 Metadata:

```text
FeedbackSeverity

BodyPart
```

를 함께 사용할 수 있다.

최종 사용자 문장은 Domain에 저장하지 않는다.

## Reason

분석 로직과 사용자 표시 문자열을 분리하고
Android Resource 및 향후 다국어 처리를 쉽게 하기 위함이다.

## Impact

기본 흐름:

```text
Analyzer
    ↓
FeedbackCode
    ↓
UI Mapping
    ↓
strings.xml
```

Backend에 저장할 경우에도
사용자 문장보다 Code를 우선한다.

---

# ADR-015 — Score Scope

Date:

```text
2026-09-27
```

Status:

```text
ACCEPTED
```

## Decision

S-care는 운동 결과에:

```text
Score
```

를 제공하는 기능을 목표로 한다.

Score는:

```text
Session 단위 결과
```

로 취급한다.

`FrameAnalysisResult`에 최종 Score를 넣지 않는다.

## Reason

한 Frame의 자세가 전체 운동 Session 점수와 동일한 의미가 아니기 때문이다.

## Impact

다음 항목은 아직 TBD이다.

```text
점수 범위

계산 공식

운동별 Weight

감점 방식
```

Score 정책 확정 전에는 Nullable을 허용한다.

---

# ADR-016 — Threshold Policy

Date:

```text
2026-09-27
```

Status:

```text
ACCEPTED
```

## Decision

운동별 판정 Threshold는
각 운동 영역에서 별도로 관리한다.

```text
SquatThresholds

LungeThresholds

PushUpThresholds

PlankThresholds
```

Threshold 숫자는:

```text
Tuning Parameter
```

로 취급한다.

## Reason

초기 각도값을 검증되지 않은 절대 기준처럼 사용하는 것을 방지하기 위함이다.

## Impact

최종 Threshold 값은 실제 Camera / 사용자 테스트 후 조정할 수 있다.

구체 Threshold 숫자는 ADR에 기록하지 않는다.

---

# ADR-017 — Android ↔ Backend API Principles

Date:

```text
2026-09-27
```

Status:

```text
ACCEPTED
```

## Decision

Android ↔ Backend API는 다음 기본 규칙을 사용한다.

```text
Base Path
→ /api/v1

JSON Naming
→ camelCase

DateTime
→ ISO-8601 / UTC

Duration
→ Millisecond

Authentication
→ JWT Access Token 우선
```

지원 ExerciseType:

```text
SQUAT
LUNGE
PUSH_UP
PLANK
```

## Reason

Android와 Backend가 병렬 개발할 때
기본 Wire Contract를 동일하게 유지하기 위함이다.

## Impact

세부 Endpoint 및 DTO는:

```text
docs/api-contract.md
```

를 따른다.

---

# ADR-018 — Backend Technology Stack

> 2026-11-09 재검토: 아래 ACCEPTED는 당시 이력을 보존한다. 현재 기본 실행은 H2 인메모리이며,
> 사용자 확정 방향에 따라 영속 DBMS는 DB 담당자 후보 비교 후 팀에서 다시 선정(TBD)한다. MySQL 필수 설치 지시로 해석하지 않는다.

Date:

```text
2026-09-27
```

Status:

```text
ACCEPTED
```

## Decision

Backend의 기본 기술 스택은 다음을 사용한다.

```text
Java

Spring Boot

Spring Security

JWT

Spring Data JPA

MySQL
```

AWS는 배포 환경으로 사용할 예정이다.

## Reason

팀 프로젝트에서 사용하기로 결정한 Backend Stack이며
현재 Backend Project도 Spring Boot 기반으로 초기화되어 있다.

## Impact

세부 AWS Architecture는 초기 Backend 기능과 Android 연동이 안정된 후 결정한다.

---

# ADR-019 — Initial Deployment Timing

Date:

```text
2026-09-27
```

Status:

```text
ACCEPTED
```

## Decision

AWS 작업은 초기 핵심 Backend 구현보다 뒤에 진행한다.

우선순위:

```text
Local Backend

↓

Authentication

↓

Exercise Record API

↓

Backend Test

↓

Android ↔ Backend Integration

↓

AWS Deployment
```

## Reason

4인 / 약 3개월 프로젝트에서
Infra 작업이 핵심 기능 개발의 병목이 되는 것을 막기 위함이다.

## Impact

AWS의 구체 Service 구성은 현재 확정하지 않는다.

---

# ADR-020 — Android Module Strategy

Date:

```text
2026-09-27
```

Status:

```text
ACCEPTED
```

## Decision

초기 Android Project는:

```text
Single app Module
```

을 유지한다.

Multi-module Architecture는 지금 도입하지 않는다.

## Reason

현재 프로젝트 규모에서 Multi-module의 관리 비용이 더 클 수 있기 때문이다.

## Impact

실제 Build 시간, Ownership, 재사용 요구가 커질 때 재검토할 수 있다.

---

# ADR-021 — Common Contract Before Exercise Parallelization

Date:

```text
2026-09-27
```

Status:

```text
ACCEPTED
```

## Decision

운동별 Analyzer 병렬 개발 전에
공통 Pose / Analysis Contract를 먼저 `main`에 반영한다.

대상 예:

```text
PoseLandmark

PosePoint

PoseFrame

PoseFrameMapper

ExerciseType

ExercisePhase

ExerciseAnalyzer

FrameAnalysisResult

PoseTrackingStatus

ExerciseSessionStatus

ExerciseSessionSummary

PostureFeedback

FeedbackCode

AngleCalculator

공통 PoseFrame Fixture
```

## Reason

각 운동 담당자가 서로 다른 공통 Model을 만들어
통합 시 대규모 수정이 발생하는 것을 방지하기 위함이다.

## Impact

공통 기반 PR 이후:

```text
Squat

Lunge

Push-up

Plank
```

개발을 병렬 진행한다.

---

# ADR-022 — 2D Joint Angle Calculation

Date:

```text
2026-10-07
```

Status:

```text
ACCEPTED
```

## Context

S-care는 MediaPipe Pose의 `PosePoint`에
정규화된 `x`, `y`, `z` 좌표를 보관한다.

운동별 자세 분석에서는 무릎, 고관절, 팔꿈치,
몸통 정렬 등의 관절 각도를 공통으로 계산해야 한다.

현재 v1은 단일 CameraX 영상과 MediaPipe Pose를 기반으로 하며,
문헌의 3D Motion Capture 관절각과 MediaPipe 영상 기반 관절각은
동일한 측정 방식이 아니다.

또한 정규화된 x축과 y축을 그대로 사용하면
Source Image의 종횡비에 따라 2D 각도가 왜곡될 수 있다.

## Decision

S-care v1의 기본 관절 각도 계산은:

```text
PosePoint.x
PosePoint.y
```

를 사용하는 2D 계산으로 한다.

`PosePoint.z`는 `PoseFrame`에 보존하지만
기본 관절 각도 계산에는 사용하지 않는다.

각도 계산 시 정규화 좌표를 다음 Source Image 크기로 보정한다.

```text
sourceWidth
sourceHeight
```

개념적으로:

```text
pixelX = normalizedX * sourceWidth
pixelY = normalizedY * sourceHeight
```

로 변환한 뒤 3점 각도를 계산한다.

## Reason

현재 초기 운동 분석은 CameraX 단일 영상의
2D Landmark 기반 자세 판정을 목표로 한다.

Source Image 크기를 반영하여
정규화 좌표의 종횡비 차이로 인한 각도 왜곡을 방지한다.

3D 좌표를 현재 기본 계산에 포함하면
운동별 Threshold와 문헌값의 해석까지 함께 다시 정의해야 하므로
v1 범위에서는 사용하지 않는다.

## Impact

공통 `AngleCalculator.calculateAngle()`은 다음 정보를 받는다.

```text
첫 번째 PosePoint
각도의 Vertex PosePoint
세 번째 PosePoint
sourceWidth
sourceHeight
```

운동별 Analyzer는 이 공통 2D 각도 계산을 사용하고,
운동 의미와 Threshold 판정은 각 Analyzer에서 담당한다.

문헌 기반 초기 Threshold는 최종 절대값으로 취급하지 않고,
실제 CameraX / MediaPipe 테스트를 통해 조정한다.

Camera 시점에 따른 2D 분석 제한은 Architecture #38을 따른다.

향후 3D 분석이 필요하면 별도의 계산 Contract를 추가한다.

---

# ADR-023 — Initial Feedback Metadata

Date:

```text
2026-10-13
```

Status:

```text
ACCEPTED
```

## Context

`PostureFeedback`은 자세 오류 식별자인 `FeedbackCode` 외에
오류의 중요도와 대상 신체 부위를 Metadata로 표현할 수 있다.

현재 모든 운동별 `FeedbackCode` 목록은 아직 확정되지 않았지만,
공통 Feedback Model에서 사용할 기본 Metadata 타입은
운동별 Analyzer 구현 전에 정의할 필요가 있다.

## Decision

S-care v1의 `FeedbackSeverity`는 다음 값으로 시작한다.

```text
WARNING
ERROR
```

의미:

```text
WARNING
→ 자세가 권장 범위에서 벗어났지만 즉시 오류로 확정하지 않는 상태

ERROR
→ Analyzer가 명확한 자세 오류 조건을 만족했다고 판단한 상태
```

S-care v1의 `BodyPart`는 다음 값으로 시작한다.

```text
SHOULDER
ELBOW
HIP
KNEE
ANKLE
TORSO
```

현재 필요하지 않은 신체 부위는 미리 추가하지 않는다.

`FeedbackCode`의 전체 목록은 이 ADR에서 확정하지 않는다.
각 운동 Analyzer 구현 시 실제 필요한 Code를 추가한다.

## Reason

현재 운동별 자세 분석에서 사용되는 주요 Landmark와 판정 대상만
공통 Metadata에 포함하여 불필요한 선행 설계를 줄인다.

또한 운동별 오류 종류는 실제 Threshold와 Analyzer 구현 과정에서
변경될 가능성이 있으므로 미리 전체 목록을 고정하지 않는다.

## Impact

공통 Analysis 영역에 다음 타입을 추가한다.

```text
FeedbackSeverity
BodyPart
```

향후 `PostureFeedback`은 이 Metadata를 사용할 수 있다.

새로운 신체 부위 또는 Severity가 실제로 필요해지면
공통 Contract 변경으로 추가한다.

---

# ADR-024 — Exercise-specific FeedbackCode

Date:

```text
2026-10-13
```

Status:

```text
ACCEPTED
```

## Context

자세 분석 Feedback은 `FeedbackCode`를 안정적인 식별자로 사용한다.

운동별 실제 Feedback 종류는 각 Analyzer의 판정 조건과
Threshold를 구현하고 테스트하는 과정에서 확정할 예정이다.

모든 운동의 Feedback Code를 하나의 공통 Enum에 미리 정의하면
운동별 병렬 개발 과정에서 공통 파일 수정이 반복될 수 있다.

## Decision

공통 `FeedbackCode`는 다음 Interface로 정의한다.

```kotlin
interface FeedbackCode {
    val value: String
}
```

운동별 실제 Feedback Code는
각 운동 영역에서 별도의 Enum으로 구현할 수 있다.

예:

```text
SquatFeedbackCode
LungeFeedbackCode
PushUpFeedbackCode
PlankFeedbackCode
```

각 Code의 `value`는 저장 또는 외부 DTO 변환 시 사용할 수 있는
안정적인 문자열 식별자로 사용한다.

운동별 실제 Code 목록은
해당 Analyzer 구현 시 필요한 범위만 확정한다.

## Reason

운동별 Feedback Code의 전체 목록을 공통 기반 단계에서
미리 고정하지 않으면서도 `PostureFeedback`,
`FrameAnalysisResult`가 사용할 공통 타입을 제공할 수 있다.

또한 운동별 개발자가 공통 Enum 하나를 반복해서 수정하는
충돌 가능성을 줄일 수 있다.

## Impact

`PostureFeedback.code`의 타입은 공통 `FeedbackCode`이다.

각 운동 Analyzer는 자신에게 필요한
운동별 FeedbackCode 구현을 사용한다.

UI와 Backend DTO 변환에서는
`FeedbackCode.value`를 안정적인 식별자로 사용할 수 있다.

운동별 Feedback Code 추가는
해당 운동 구현과 테스트 과정에서 진행한다.

---

# ADR-025 — Session Timestamp Type

Date:

```text
2026-10-13
```

Status:

```text
ACCEPTED
```

## Decision

`ExerciseSessionSummary.startedAt`과 `endedAt`은
`java.time.Instant`를 사용한다.

Android `minSdk 24`에서 `java.time` 사용을 지원하기 위해
Core Library Desugaring을 활성화한다.

분석 프레임의 `timestampMs`와 세션 시각은
서로 다른 시간 개념으로 유지한다.

- `PoseFrame.timestampMs`
  - monotonic analysis timestamp
  - 프레임 순서와 경과 시간 계산용

- `ExerciseSessionSummary.startedAt`, `endedAt`
  - UTC 실제 시점
  - 저장 및 API 전송용

## Reason

분석용 monotonic 시간과 실제 기록 시각을 명확하게 분리하고,
세션 시각의 UTC 의미를 타입 수준에서 표현하기 위해
`Instant`를 사용한다.

## Impact

Android 앱은 Core Library Desugaring 의존성을 사용한다.

API 계층에서는 `Instant`를 ISO-8601 UTC 문자열로 변환할 수 있다.

---

# 3. 현재 TBD Decisions

다음 항목은 아직 ADR로 확정하지 않는다.

---

## TBD-001 — Visibility / Presence Threshold

아직 확정하지 않음:

```text
MIN_VISIBILITY

MIN_PRESENCE
```

공통 Pose 품질 정책 자체는 사용하지만
실제 수치는 테스트 후 조정한다.

`visibility` / `presence`의 `null` 처리 규칙은 확정한다.

```text
null
→ 해당 Confidence 검사 생략

값 존재 + Threshold 미만
→ LOW_CONFIDENCE 후보

Required Landmark 자체 누락
→ LOW_CONFIDENCE
```

따라서 TBD로 남는 것은
`MIN_VISIBILITY`, `MIN_PRESENCE`의 실제 숫자이다.

---

## TBD-002 — Front Camera Support

아직 확정하지 않음:

```text
Front Camera 지원 여부

Preview Mirror

사용자 기준 좌우 표현

Front Camera Analysis Coordinate
```

초기 분석은 Back Camera 기준으로 진행한다.

---

## TBD-003 — Score Formula

아직 확정하지 않음:

```text
Score Range

Calculation Formula

운동별 Weight

Feedback 감점 방식
```

---

## TBD-004 — Authentication Detail

아직 확정하지 않음:

```text
Login Identifier

Signup Field

Password Policy

Access Token Expiration

Refresh Token

Logout Policy
```

JWT Access Token 우선 사용이라는 큰 방향만 확정되어 있다.

---

## TBD-005 — Pagination Contract

아직 확정하지 않음:

```text
0-based / 1-based

Default Size

Maximum Size

Sort

Response Shape
```

Record 화면 요구사항과 함께 확정한다.

---

## TBD-006 — Database Migration Tool

아직 확정하지 않음:

```text
Flyway

Liquibase

기타 방식
```

`ddl-auto=update`에 장기적으로 의존하지 않는 방향은 유지한다.

공유 DB / 배포 환경 도입 전에 결정한다.

---

## TBD-007 — Goal API

목표 관리 기능의:

```text
Domain

Endpoint

Request

Response

진행 상태 계산 방식
```

은 아직 확정하지 않는다.

---

## TBD-008 — AWS Architecture

아직 확정하지 않음:

```text
EC2

RDS

Elastic Beanstalk

ECS

기타 AWS 서비스 조합
```

Local Backend와 API Integration 완료 후 결정한다.

---

# 4. ADR로 관리하지 않는 항목

다음 내용은 원칙적으로 ADR 대상이 아니다.

```text
함수 이름

Private Function 분리

Threshold 실제 숫자

간단한 Class 이름 변경

Test 함수 이름

Log Tag

Formatting

Import 스타일

단순 UI Component 구조

단순 Bug Fix 방식
```

이 내용은 필요에 따라:

```text
architecture.md

development-guidelines.md

실제 코드
```

에서 관리한다.

---

# 5. 현재 Accepted Decision 요약

```text
Android
→ Kotlin + Jetpack Compose
→ minSdk 24

Camera
→ CameraX

Pose
→ MediaPipe Pose Landmarker

Pose Analysis
→ Android On-device

Video / Raw Pose Stream
→ Backend에 저장 / 지속 전송하지 않음

MediaPipe Boundary
→ PoseFrame Adapter 사용

Coordinate
→ Rotation 보정 후 normalized canonical coordinate
→ Preview Crop / Mirror와 분리
→ 초기 Back Camera 기준

Pose Timestamp
→ Monotonic

Analyzer
→ Session당 Stateful Instance

Realtime Result
→ FrameAnalysisResult

Session Result
→ ExerciseSessionSummary

Pose 상태
→ PoseTrackingStatus

Session 상태
→ ExerciseSessionStatus

Movement Phase
→ 운동별 Enum

반복 운동
→ repetitionCount

Plank
→ holdDurationMs

Feedback
→ FeedbackCode 중심

Score
→ Session 수준
→ 계산 공식은 TBD

Threshold
→ 운동별 관리
→ 실제 숫자는 Test 후 조정

API
→ /api/v1
→ camelCase
→ ISO-8601 UTC
→ JWT Access Token 우선

Backend
→ Spring Boot + Java + Security + JWT + JPA (DB 선택은 ADR-018의 재검토 주석 참조)

AWS
→ 핵심 Local / API Integration 이후

Android Module
→ Single app Module

병렬 개발
→ 공통 Pose / Analysis Contract가 main에 반영된 후 시작
```

---

# 6. Decision Log 핵심 원칙

```text
나중에 바꾸기 비싼 결정만 ADR에 기록한다.

구현 세부사항을 ADR로 과도하게 고정하지 않는다.

TBD 항목을 AI Agent가 임의로 확정하지 않는다.

Architecture 변경 시 관련 문서도 함께 갱신한다.

기존 중요한 Decision을 변경하면
필요한 경우 SUPERSEDED + 새 ADR 방식으로 기록한다.
```

---

# 7. 추가 확정사항 및 TBD 보충

## 운동 설정 입력

반복 운동의 목표 횟수와 목표 세트 수는 사용자가 운동 시작 전에 직접 입력한다.

기본 흐름:

```text
운동 선택
        ↓
운동 준비 / 설정
        ↓
목표 횟수 입력
        ↓
목표 세트 수 입력
        ↓
운동 시작
```

Plank는 사용자 승인에 따라 세트별 목표 유지 시간과 세트 수를 별도로 설정한다. 기본 판독 기준은 기존 INITIAL을 유지하며, Easy/Strict 수치와 Custom sensitivity 매핑은 TBD다. Custom 적용은 보류하고 목표 세트 완료와 수동 다음 세트만 연결한다.

## Score 관련 보충

Score 기능 제공과 기본 Score 공식 TBD는 ADR-015 및 TBD-003을 따른다.
다음 항목을 추가 TBD로 유지한다.

```text
반복별 점수 계산 공식

세션 전체 점수 계산 공식

Plank 점수 계산 방식

pose_score 최종 데이터 타입

repetition_score 최종 데이터 타입
```

임의의 Score 공식이나 감점 기준을 만들지 않는다.

개발 순서는 다음 방향을 따른다.

```text
Landmark 추출
        ↓
Feature 계산
        ↓
Movement State 판정
        ↓
반복 횟수 / 유지 시간 판정
        ↓
자세 오류 판정
        ↓
실시간 Feedback
        ↓
Score
```

## 인증 관련 TBD 유지

인증 관련 미정사항은 TBD-004를 따른다.
세부 정책은 Backend 담당자의 결정을 대기한다.

## 반복 운동 세션 PR 1 확정사항

- 반복 목표는 SQUAT / LUNGE / PUSH_UP에 적용하며 시작 이후 변경하지 않는다.
- 세션 시간은 사용자 `운동 시작하기`에 대응하는 `start()` 이벤트부터 측정한다.
  최초 TOP 준비, 일시정지, 자유 휴식, 종료 확인 및 저장 대기를 포함한다.
- UTC 시작·종료 시각과 monotonic 전체 경과 시간, 분석 프레임 timestamp는 구분한다.
- 다음 세트와 재개는 수동 요청 후 새 구간의 실제 TOP 준비 증거를 요구한다.
- 중간 종료 선택은 계속 운동 / 현재 기록 저장하고 종료 / 기록 없이 나가기이다.
  기록 폐기는 별도 재확인을 거친다.
- 저장 선택과 종료 확정은 분리한다. 저장 후보는 불변이며 저장 성공 시 후보를 최종화한다.
- 최종 미저장 확인 후 자동 재개하지 않고 다시 저장 / 운동 복귀 선택을 기다린다.
  다시 저장은 같은 후보·새 요청 ID, 운동 복귀 후 재종료는 새 후보·새 요청 ID를 사용한다.
- 결과 불명확 시 동일 후보·요청 ID를 유지하고 운동 복귀를 차단한다.
- 실제 Backend 저장 결과 분류, 중복 방지, 결과 조회, 영구 보존은 후속 계약·구현 대상이다.
  PR 1의 가짜 결과 입력 검증을 실제 서버 보장으로 취급하지 않는다.

## Live v2 음성 코칭 반복 정책

- 시각 feedback과 동일한 FeedbackCode 및 severity의 논리적 command를 중복 억제한다. 중립 분석은 자세 정상 판정이나 음성 칭찬으로 변환하지 않는다.
- 동일 오류 시간 기반 재안내 cooldown은 TBD로 유지한다. 근거 없는 초 단위 값을 구현하지 않으며 Custom sensitivity와의 수치 매핑도 확정하지 않는다.
- Android TTS는 Live composition 수명에 한정한다. 초기화·한국어 지원·발화 실패 시 시각 코칭과 운동 이벤트는 계속 사용 가능하다.

## Android Record 연동의 보수적 저장 판정

- 운동 정상 완료와 서버 기록 저장 성공을 분리한다. Result의 로컬 metric은 네트워크 결과로 변경하지 않는다.
- 동일 후보 재전송은 같은 candidate ID와 불변 payload를 사용한다. 요청 ID는 Android 내부 attempt 식별자로만 사용한다.
- 201 + 유효하고 일치하는 응답만 저장 성공으로 판정한다. timeout/전송 실패/응답 파싱 실패/5xx는 결과 불명확이다. 알려진 400/401/403 거절도 앞선 불명확 attempt가 있으면 최종 미저장을 뜻하지 않는다.
- 409는 저장 성공이 아니며 새 candidate 생성으로 우회하지 않는다. 서버 충돌의 Controller/UX 표현과 최종 미저장 확인 계약이 해결되기 전에는 Live 중간 저장을 활성화하지 않는다.
- 초기 Record 경계에서는 HTTPS 주소·로그인 token 공급을 연결하지 않았다. 이후 Auth/App 연결 범위는 아래 별도 항목을 따른다. 토큰 영구 저장·refresh/logout의 미확정 정책은 그대로 유지한다.
- score/feedback aggregation/timezone/calendar/monthly/weekly 및 프로세스 종료 후 미확정 저장 복구 정책은 기존 미결정 상태를 유지한다.

## Android Auth + 정상 완료 Record 연결 범위

- 앱 진입은 in-memory Auth gate를 사용한다. 이메일 인증 후 Signup 성공은 Login 복귀이며, 실제 Login의 유효한 Bearer token 응답만 인증 상태를 만든다. 이메일 수정은 이전 인증과 지연 응답을 무효화한다.
- Activity ViewModelStore의 앱 연결 owner가 같은 Auth session과 Record repository/persistence를 유지한다. 프로세스 종료 후 자동 로그인/미확정 저장 복구는 제공하지 않는다. 계정 context가 바뀐 후보의 전송 차단을 유지한다.
- 기존 정상 완료 Record 경계를 앱에 주입한다. Live 중간 저장은 비활성으로 유지하며 409/최종 미저장/종료 중 요청의 미확정 계약을 확장하지 않는다.
- HTTPS URL은 외부 build/config로만 제공한다. 기본 host, cleartext 예외, 자동 refresh, 토큰 영구 저장은 추가하지 않는다. 실제 HTTPS endpoint가 없으면 real Backend E2E는 차단된 것으로 보고한다.
- 위 항목은 이번 Android 연결의 구현 범위다. API/인증 수명주기 문서의 TBD를 FIXED로 변경하는 결정이 아니다.


## Android TTS Voice Coaching v1

- 기존 Live v2 범위와 달리 이번 요청에서 기기별 음성 ON/OFF 영구 저장을 승인했다. SharedPreferences의 기본값은 ON이며 계정/토큰과 독립적이다. 읽기 실패는 OFF로 보호하고, 쓰기 실패는 이번 실행의 선택을 유지하되 저장 미확인 안내를 제공한다.
- OFF는 즉시 stop하고, ON·포그라운드 복귀·새 음성 자원은 현재 증거에 장벽을 설정해 새 유효 분석 전 재생하지 않는다. 타이머/cooldown은 추가하지 않는다.
- 발화 중/대기 중 프레임 변화는 계속 끊어 읽지 않고 최신 피드백으로 합친다. onStart 전의 큐 수락을 실제 발화 중으로 표시하지 않는다. 이전 프레임·구간·세션을 재생하지 않는다.
- 음성 자원은 Live composition이 소유하고 기기 설정만 애플리케이션 범위로 공유한다. Analyzer/세션/Backend/인증 계약은 변경하지 않는다.


## 2026-11-09 — 루틴 제품 정책 및 문서 상태 구분

- [루틴 요구사항 R01~R35](routine-requirements.md)를 사용자 확정 제품 정책(DECIDED)으로 관리한다. 구현은 PLANNED다.
- 다음 운동은 수동 시작; 중복 종목 항목·부분 실적·루틴/개별 기록·실행 시점 스냅샷을 구분한다.
- 서버 진행 보관, 앱 재실행/다중 기기 권한 확인, 계정별 로컬 재시도·충돌 기록과 중단 시간은 요구사항 문서가 기준이다.
- R30 루틴 중 로그아웃은 현재 개별 세션 탐색 제한을 소급 변경하지 않는다. 차이는 [현황](current-implementation-status.md)에 기록한다.
- AI Coach/Premium은 후속 범위(DEFERRED), 상세 모델/입출력/결제는 TBD. TTS와 별개다.
- 영속 DBMS·Migration·점수 공식·신규 API는 미확정이다. 기존 ADR 번호·API 승인 상태를 구현 관측만으로 변경하지 않는다.


## 2026-11-16 사용자 요청 통합본

사용자가 메인·PostgreSQL·SMTP 세 ZIP의 통합을 명시적으로 요청했습니다. 이 통합본의 기본 실행은
PostgreSQL 17 + Flyway V1/V2 + Mailpit SMTP입니다. H2는 회귀 테스트용으로 명시적으로 선택합니다.
Android는 메인 분석기와 루틴 코드를 유지하고, 세트·선택 관절 각도 저장 및 조회만 연결했습니다.
실제 SMTP는 postgresql,smtp 프로필에서 환경변수로 설정합니다. 기존 임계값과 최종 점수 정책은 변경하지 않습니다.
상세: [통합 안내](integration-guide.ko.md), [상세 저장 계약](integrated-record-contract.md).


## 2026-11-17 사용자 요청: 회원용 티그리스 GPT 피드백

사용자가 일반 회원의 티그리스 피드백 연결을 요청하고 제공한 AI+ 가이드의 GPT 모델 사용을 선택했다. 기존 점수 공식을 확정하거나 변경하지 않고 별도 측정 근거 기반 코칭을 구현한다. 기본 모델은 가이드의 gpt-6-sol이며, 회원의 명시적 외부 전송 동의와 철회·게시 경계를 적용한다. [최신 계약과 사용법](tigris-member-feedback.ko.md), [실제 검증 범위](tigris-feedback-report-2026-11-17.ko.md)를 확인한다. 실제 티그리스 실호출은 키 준비 후 별도로 확인한다.


## 2026-11-17 사용자 허가에 따른 실제 티그리스 검증

기관 키 사용 허가를 받았다는 사용자의 명시적 지시에 따라 로컬 서버 전용 키 설정과 합성 운동의 실제 gpt-6-sol 호출을 수행했다. 검증된 피드백 저장과 PostgreSQL/서버 재시작 후 동일 조회를 확인했다. 키는 Git·배포 소스·APK에 넣지 않는다. Google Cloud 배포는 별도 단계다. [검증 결과](tigris-feedback-report-2026-11-17.ko.md).

## 2026-11-17 Google Cloud 시제품 배포 준비

사용자의 다음 단계 진행 요청에 따라 Cloud Run + Cloud SQL PostgreSQL 17 + Secret Manager 배포 구성을 준비했다. 기존 Scheduled AI worker를 유지하기 위해 최소 1 인스턴스와 CPU 상시 할당을 사용한다. 실제 프로젝트·결제·SMTP 설정 전 리소스 생성은 수행하지 않았다. GCP 프로필과 공개 프로세스 상태 경로를 추가했으며 운동/기존 API/DB 스키마 계약은 유지한다. [실행·비용·복구와 검증 한계](gcp-deployment.ko.md).

## 2026-11-17 사용자 계정으로 Google Cloud 실제 배포

사용자의 명시적인 배포 요청에 따라 본인 계정의 새 `scare-prototype-261117` 프로젝트와 무료 체험 결제 연결을 확인하고 실제 Cloud Run/Cloud SQL/Secret Manager/Cloud Build/Artifact Registry를 구성했다. 사용자가 Gmail 앱 비밀번호와 S-care 이메일 인증 코드를 비공개 로컬 입력 화면에 직접 입력했다. 실제 가입·로그인·DB 저장·GPT 피드백 3개·서버 revision 교체 후 보존을 확인하고 Cloud URL APK를 빌드했다. 유료 계정 업그레이드는 하지 않았으며 실기기 카메라 검증은 남아 있다. [최종 결과와 운영 안내](gcp-live-report-2026-11-17.ko.md).

## 2026-11-17 갤럭시 S10 사용 피드백에 따른 앱 수정

사용자가 기존 APK의 가입·로그인·메일·카메라·프로필 조회를 확인하고 미작동 메뉴, 단계별 TTS, 카메라 준비·전환·조절, AI 코치를 수정해 달라고 요청했다. 기존 운동 판정 기준과 Backend API를 유지하면서 기본 5초(기기 설정 3~10초)의 연속 준비 증거와 자동 추적 복구를 추가한다. 직접 일시정지·앱 백그라운드는 기존 수동 재개를 유지한다. 전면 카메라는 Preview/Overlay만 미러링하고 분석 좌표 및 관절 이름을 바꾸지 않는다. 목표 설정은 계정 Goal API를 확정하지 않는 기기 내 다음 운동 기본값이다. AI 코치는 기존 회원 동의·기록별 피드백 API를 사용한다. 이는 과거의 전면 지원 보류·AI 코치 비활성 및 추적 오류 수동 재개 설명에 대한 사용자 요청 범위의 변경이다. 신체 정보는 기존 프로필 API를 사용하며 DB 스키마·의존성·권한·운동 Threshold·점수 공식은 바꾸지 않는다. [변경 파일·검증·실기기 확인 한계](device-feedback-fixes-2026-11-17.ko.md).
