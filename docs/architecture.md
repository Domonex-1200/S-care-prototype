> 2026-11-16 통합본: 기본 DB는 PostgreSQL, 마이그레이션은 Flyway, 로컬 메일은 Mailpit입니다. 최신 실행 방법과 추가 계약은 [통합 안내](integration-guide.ko.md)를 참고하세요. 아래의 이전 H2 기본값·DBMS TBD 설명은 과거 상태입니다.

# S-care Architecture

이 문서는 S-care 프로젝트의 전체 Software Architecture와
Android 자세 분석의 공통 Contract를 정의한다.

이 문서의 목적은 4명의 팀원이 각자의 기능을 병렬 개발하더라도
동일한 입력, 출력, 좌표계, 상태 모델을 사용하여 최종 통합이 가능하도록 하는 것이다.

---

# 1. Architecture 기본 원칙

S-care는 다음 원칙을 따른다.

```text
Camera 구현과 운동 분석을 분리한다.

MediaPipe 구현과 운동 분석을 분리한다.

운동별 Analyzer는 동일한 Pose 입력 Contract를 사용한다.

실시간 Frame 분석 결과와 운동 Session 최종 결과를 분리한다.

Pose Tracking 상태와 Exercise Session 상태를 분리한다.

운동별 Phase는 각 운동이 독립적으로 관리한다.

UI는 MediaPipe 구현 세부사항을 직접 알지 않는다.

Backend는 실시간 Pose 분석을 수행하지 않는다.

영상과 Raw Pose Sequence를 서버에 저장하지 않는다.
```

---

# 2. 현재 구현 상태

2026-11-09 코드 확인 기준 네 운동 Analyzer, PoseFrame/Mapper/Overlay, 반복/플랭크 세션,
운동 화면·Result·Auth·My·Records GET/POST와 기기 TTS 설정이 구현되어 있다.
전체 기능의 실제 기기 정확도·운영 준비 완료를 뜻하지 않는다.
기준 커밋/코드/테스트별 상세는 [현재 구현 현황](current-implementation-status.md)에 단일 관리한다.

---

# 3. 목표 Architecture와 현재 구현 구분

PoseLandmark/PosePoint/PoseFrame/PoseFrameMapper, ExerciseAnalyzer, FrameAnalysisResult,
PoseTrackingStatus, ExerciseSessionStatus, ExerciseSessionSummary는 현재 코드에 존재한다.
Presentation은 하나의 ExerciseViewModel이 아니라 운동별 ViewModel/UiState와 Runtime을 사용한다.
루틴 Domain·실행 스냅샷·오프라인 동기화·기기 전환은 향후 구현이다.
이름이 설계에 있다는 이유로 새 클래스/계층을 미리 만들지 않는다.

---

# 4. 전체 System Architecture

```text
S-care
│
├─ Android Application
│  │
│  ├─ CameraX
│  ├─ MediaPipe Pose
│  ├─ Pose Domain
│  ├─ Exercise Analysis
│  ├─ Exercise Session
│  ├─ Jetpack Compose UI
│  └─ Backend API Client
│
└─ Backend
   │
   ├─ Spring Boot
   ├─ Spring Security
   ├─ JWT
   ├─ JPA
   ├─ 현재 H2 인메모리 / 영속 DBMS TBD
   └─ AWS (후속 검토)
```

자세 분석은 Android 기기 내부에서 수행한다.

Backend는 사용자 인증, 운동 기록 저장 및 조회 등
영속적인 서비스 기능을 담당한다.

---

# 5. Android 전체 데이터 흐름

실시간 자세 분석의 목표 흐름:

```text
CameraX
    ↓
ImageAnalysis
    ↓
FrameAnalyzer
    ↓
MediaPipe Pose Landmarker
    ↓
PoseLandmarkerResult
    ↓
PoseFrameMapper
    ↓
PoseFrame
    ↓
ExerciseAnalyzer
    ↓
FrameAnalysisResult
    ↓
ExerciseViewModel
    ↓
ExerciseUiState
    ↓
Compose UI
```

운동 종료 시:

```text
Exercise Session 종료
        ↓
ExerciseSessionSummary
        ↓
ExerciseRecordCreateRequest
        ↓
ExerciseRepository
        ↓
Backend API
```

`FrameAnalysisResult`와 `ExerciseSessionSummary`는 서로 다른 책임을 가진다.

---

# 6. Camera Layer

Package:

```text
com.scare.app.camera
```

현재 및 향후 주요 역할:

```text
Camera Preview

Camera Lifecycle

Camera Selector

ImageAnalysis

ImageProxy 처리

Preview Coordinate 변환

Pose Overlay 표시
```

Camera Layer에서 다음을 수행하지 않는다.

```text
Squat 자세 판정

Lunge 자세 판정

Push-up 자세 판정

Plank 자세 판정

Rep Count 계산

Exercise Score 계산
```

운동 의미 판단은 Analysis Layer에서 수행한다.

---

# 7. FrameAnalyzer 책임

`FrameAnalyzer`는 CameraX ImageAnalysis와 MediaPipe 사이의 연결을 담당한다.

주요 책임:

```text
ImageProxy 수신

RGBA Bitmap 변환

Camera Rotation 적용

MPImage 생성

MediaPipe 분석 호출

ImageProxy Resource 정리
```

현재 구현처럼 Camera Frame을 MediaPipe가 해석할 수 있는
올바른 방향으로 회전한 뒤 분석에 전달한다.

FrameAnalyzer는 운동별 Algorithm을 포함하지 않는다.

---

# 8. Pose Layer

Package:

```text
com.scare.app.pose
```

목표 구조:

```text
pose/
├─ PoseLandmarkerHelper.kt
├─ PoseFrameMapper.kt
├─ PoseFrame.kt
├─ PosePoint.kt
└─ PoseLandmark.kt
```

Pose Layer는 외부 MediaPipe 표현을
S-care 내부 Pose Domain으로 변환하는 Adapter 역할을 한다.

---

# 9. MediaPipe Boundary

다음 MediaPipe 타입은 가능한 한 `pose` 영역 밖으로 노출하지 않는다.

```text
PoseLandmarkerResult

NormalizedLandmark

MPImage
```

운동 Analyzer는 MediaPipe 타입을 직접 import하지 않는다.

목표:

```text
MediaPipe Library
      ↓
Pose Layer
      ↓
S-care Domain
```

---

# 10. Canonical Pose Coordinate 규약

운동 분석에서 사용하는 Pose 좌표는 하나의 공통 규약으로 통일한다.

S-care의 Canonical Pose Coordinate는 다음을 기준으로 한다.

```text
1. Camera Frame의 rotationDegrees를 적용한 뒤
   MediaPipe에 전달된 이미지 기준이다.

2. 좌표는 MediaPipe가 제공하는 normalized coordinate를 사용한다.

3. x는 분석 이미지의 왼쪽 → 오른쪽 방향이다.

4. y는 분석 이미지의 위 → 아래 방향이다.

5. z는 MediaPipe가 제공하는 상대적 depth 값을 유지한다.

6. Preview의 FILL_CENTER crop을 PoseFrame 좌표에 적용하지 않는다.

7. 화면 Mirror를 PoseFrame 좌표에 적용하지 않는다.

8. 화면 표시를 위한 Crop / Scale / Mirror는 Overlay 계층에서 처리한다.
```

즉:

```text
Analysis Coordinate
≠
Preview Pixel Coordinate
```

이다.

---

# 11. Camera Direction 정책

> 2026-11-17 사용자 요청에 따른 최신 앱 정책: 전면·후면 카메라 선택을 지원한다. 기본 렌즈는 기기 설정으로 저장한다. 전면 Preview 및 Overlay만 미러링하며 분석용 PoseFrame 좌표·관절 이름은 그대로 유지한다. 렌즈 전환이나 줌·노출 조절 시 이전 측정 구간을 종료하고 새 준비 증거를 요구한다. 아래의 후면 전용·향후 결정 설명은 이전 기준이다. 새 APK의 실기기 전면 정렬 검증은 남아 있다. [상세 변경·검증](device-feedback-fixes-2026-11-17.ko.md).

현재 S-care의 자세 분석 기본 Camera는:

```text
Back Camera
```

를 기준으로 한다.

현재 구현 역시:

```text
CameraSelector.DEFAULT_BACK_CAMERA
```

를 사용한다.

초기 운동 분석 개발에서는 Back Camera 기준으로 Contract를 안정화한다.

Front Camera 분석 지원은 현재 공통 개발 범위에서 필수로 하지 않는다.

Front Camera를 향후 지원할 경우 다음 항목을 별도 결정한다.

```text
Preview Mirroring

Analysis Coordinate

Left / Right 표시

Overlay Mirroring

사용자 기준 좌우 표시
```

이 결정 전에는 Front Camera용 좌표 보정을 각 운동 Analyzer에 개별 구현하지 않는다.

---

# 12. Preview Crop / Scale 규칙

현재 Preview는 `FILL_CENTER`를 사용할 수 있다.

`FILL_CENTER`에서는 Camera Image와 화면 비율이 다르면 일부 영역이 Crop될 수 있다.

이 Crop은 운동 분석 좌표를 변경하지 않는다.

구조:

```text
PoseFrame
→ Canonical Normalized Coordinate
```

화면 표시:

```text
PoseFrame
        ↓
Preview Size 확인
        ↓
Scale Factor 계산
        ↓
FILL_CENTER Crop Offset 계산
        ↓
Pixel Coordinate
        ↓
PoseOverlay
```

Overlay Coordinate 변환과 운동 분석 계산을 분리한다.

---

# 13. PoseLandmark

MediaPipe Landmark Index 숫자를 운동 Analyzer 전체에 직접 노출하지 않는다.

예상 구조:

```kotlin
enum class PoseLandmark {
    LEFT_SHOULDER,
    RIGHT_SHOULDER,

    LEFT_ELBOW,
    RIGHT_ELBOW,

    LEFT_WRIST,
    RIGHT_WRIST,

    LEFT_HIP,
    RIGHT_HIP,

    LEFT_KNEE,
    RIGHT_KNEE,

    LEFT_ANKLE,
    RIGHT_ANKLE
}
```

필요한 Landmark는 이후 확장할 수 있다.

MediaPipe Index와 `PoseLandmark`의 Mapping은 Pose Layer에서 담당한다.

---

# 14. PosePoint

한 Landmark의 분석용 데이터를 나타낸다.

목표 구조:

```kotlin
data class PosePoint(
    val landmark: PoseLandmark,
    val x: Float,
    val y: Float,
    val z: Float,
    val visibility: Float?,
    val presence: Float?
)
```

좌표:

```text
x / y / z
→ Canonical Pose Coordinate
```

화면 Pixel Coordinate는 저장하지 않는다.

---

# 15. Pose 품질 판정 책임

Pose 품질 판정의 책임을 다음과 같이 구분한다.

```text
PoseFrameMapper
→ MediaPipe Result를 PoseFrame으로 변환
→ 운동별 필요한 Landmark를 판단하지 않음
→ PoseTrackingStatus를 결정하지 않음

ExerciseAnalyzer
→ 해당 운동에 필요한 Required Landmark 집합을 정의

공통 Pose 품질 정책
→ PoseFrame + Required Landmark를 기준으로
  PoseTrackingStatus를 판단
```

즉 운동마다 필요한 Landmark는 다를 수 있지만,
품질을 판단하는 기본 규칙은 공통으로 사용한다.

예:

```text
Squat
→ Shoulder / Hip / Knee / Ankle

Push-up
→ Shoulder / Elbow / Wrist / Hip / Knee / Ankle
```

---

## PoseTrackingStatus 판정

기본 의미는 다음과 같다.

```text
NO_POSE

PoseFrame에 검출된 Pose Landmark가 없음
```

```text
LOW_CONFIDENCE

Pose는 검출되었지만
현재 운동에 필요한 Required Landmark가 없거나
공통 Pose 품질 기준을 만족하지 못함
```

```text
TRACKING

현재 운동에 필요한 Required Landmark가 존재하고
공통 Pose 품질 기준을 만족함
```

운동별 Analyzer가 서로 다른 임의의
visibility / presence 기준을 만들지 않는다.

실제 숫자 Threshold:

```text
MIN_VISIBILITY
MIN_PRESENCE
```

는 현재 TBD이며 테스트 후 결정한다.

Threshold가 확정되면 공통 위치에서 관리한다.

`visibility` 또는 `presence` 값이 `null`인 경우에는
해당 Confidence 항목의 검사를 생략한다.

`null` 자체를 낮은 Confidence 값으로 간주하지 않는다.

Required Landmark 자체가 `PoseFrame.points`에 없는 경우에는
`LOW_CONFIDENCE`로 처리한다.

Confidence 값이 존재하는 경우에만
공통 Threshold와 비교한다.

---

## Required Landmark 책임

각 운동 Analyzer는 자신이 분석에 필요로 하는
Landmark 집합을 명확하게 정의한다.

예:

```text
SquatAnalyzer
→ Squat 분석에 필요한 Landmark

LungeAnalyzer
→ Lunge 분석에 필요한 Landmark

PushUpAnalyzer
→ Push-up 분석에 필요한 Landmark

PlankAnalyzer
→ Plank 분석에 필요한 Landmark
```

Required Landmark가 부족한 Frame에서는
운동 Phase, Rep Count, Hold Duration 등의
새로운 상태 전이를 진행하지 않는다.

임의의 좌표를 생성해서 계산하지 않는다.

---

# 16. Missing Landmark 정책

`PoseFrameMapper`는 MediaPipe 결과를 가능한 범위에서
`PoseFrame`으로 변환한다.

Pose 자체가 검출되지 않은 Frame도
timestamp와 source metadata를 유지할 수 있도록
빈 `points`를 가진 PoseFrame으로 표현할 수 있다.

예:

```text
PoseFrame
points = emptyMap()
```

이 경우:

```text
PoseTrackingStatus.NO_POSE
```

로 처리한다.

Pose는 존재하지만 현재 운동에 필요한 Landmark가 일부 없거나
공통 품질 기준을 충족하지 못하면:

```text
PoseTrackingStatus.LOW_CONFIDENCE
```

로 처리한다.

필수 Landmark가 없는 경우 다음처럼 처리하지 않는다.

```text
Missing Landmark
→ (0, 0) 좌표 생성
→ Angle 계산
```

해당 Frame에서는 새로운 운동 상태 전이를 진행하지 않는다.

예:

```text
Rep 증가 금지

Phase 전환 금지

Plank Hold 시간의 유효 누적 여부는
해당 운동 정책에 따라 처리
```

---

# 17. PoseFrame

`PoseFrame`은 한 분석 Frame의 Canonical Pose 정보를 표현한다.

목표 구조:

```kotlin
data class PoseFrame(
    val timestampMs: Long,
    val points: Map<PoseLandmark, PosePoint>,
    val sourceWidth: Int,
    val sourceHeight: Int
)
```

`isMirrored`는 PoseFrame에 포함하지 않는다.

이유:

```text
운동 분석의 Canonical Coordinate는 Mirror되지 않는다.

Preview Mirroring은 Presentation 책임이다.
```

`sourceWidth`, `sourceHeight`는 운동 판정보다
Preview / Overlay Coordinate 변환을 위한 Source Image Metadata로 사용한다.

운동 Analyzer는 특별한 이유가 없는 한
Pixel 크기에 의존하지 않는다.

`sourceWidth`와 `sourceHeight`는:

```text
ImageProxy의 원본 크기
```

가 아니라:

```text
rotationDegrees를 적용한 뒤
실제로 MediaPipe에 전달된 분석 이미지의 Pixel 크기
```

를 의미한다.

즉:

```text
ImageProxy
    ↓
rotationDegrees 적용
    ↓
Rotated Bitmap / MPImage
    ↓
MediaPipe
```

에서 MediaPipe에 전달된 이미지 기준:

```text
sourceWidth
sourceHeight
```

를 저장한다.

이 값은:

```text
PreviewView 크기

Screen 크기

FILL_CENTER 적용 후 크기
```

가 아니다.

주 사용 목적은 PoseFrame의 Normalized Coordinate를
Overlay Pixel Coordinate로 변환하기 위한 Source Metadata이다.

운동 Analyzer는 특별한 이유가 없는 한
`sourceWidth`와 `sourceHeight`에 의존하지 않는다.

---

# 18. PoseFrame Timestamp 규칙

`PoseFrame.timestampMs`는 Server 시간이나 UTC 시간이 아니다.

분석용 Monotonic Timestamp를 사용한다.

기준:

```text
SystemClock.uptimeMillis()
```

또는 동일한 성질의 Monotonic Clock을 사용한다.

목적:

```text
Frame 순서

Phase Transition 시간

Debounce

Plank Hold Duration

운동 동작 Timing
```

에 사용한다.

다음과 혼동하지 않는다.

```text
startedAt
endedAt
createdAt
```

이 값들은 Backend 기록을 위한 실제 DateTime이며
ISO-8601 / UTC 기준을 사용한다.

---

# 19. PoseFrameMapper

MediaPipe Result를 `PoseFrame`으로 변환한다.

목표 흐름:

```text
PoseLandmarkerResult
        ↓
PoseFrameMapper
        ↓
PoseFrame
```

책임:

```text
MediaPipe Landmark → PoseLandmark Mapping

Normalized Coordinate 전달

Visibility / Presence 전달

Timestamp 전달

Source Image Size 전달
```

운동별 판정은 수행하지 않는다.

Pose가 검출되지 않은 경우에도
해당 분석 Frame의 timestamp와 source metadata는 유지하며
빈 points를 가진 PoseFrame으로 표현할 수 있음

`PoseFrameMapper`는 `PoseTrackingStatus`를 결정하지 않는다.

운동별 Required Landmark를 알지 못하기 때문에
Pose 품질 판정은 Analyzer와 공통 Pose 품질 정책의 책임이다.

---

# 20. Analysis Layer

Package:

```text
com.scare.app.analysis
```

목표 구조:

```text
analysis/
│
├─ common/
│  ├─ ExerciseType.kt
│  ├─ ExerciseAnalyzer.kt
│  ├─ ExercisePhase.kt
│  ├─ FrameAnalysisResult.kt
│  ├─ PoseTrackingStatus.kt
│  ├─ ExerciseSessionStatus.kt
│  ├─ ExerciseSessionSummary.kt
│  ├─ AngleCalculator.kt
│  ├─ PostureFeedback.kt
│  ├─ FeedbackCode.kt
│  ├─ FeedbackSeverity.kt
│  └─ BodyPart.kt
│
├─ squat/
│  ├─ SquatAnalyzer.kt
│  ├─ SquatPhase.kt
│  └─ SquatThresholds.kt
│
├─ lunge/
│  ├─ LungeAnalyzer.kt
│  ├─ LungePhase.kt
│  └─ LungeThresholds.kt
│
├─ pushup/
│  ├─ PushUpAnalyzer.kt
│  ├─ PushUpPhase.kt
│  └─ PushUpThresholds.kt
│
└─ plank/
   ├─ PlankAnalyzer.kt
   ├─ PlankPhase.kt
   └─ PlankThresholds.kt
```

모든 파일을 처음부터 만들 필요는 없다.

공통 기반 구현 순서에 따라 필요한 파일을 추가한다.

---

## Presentation / UI Package Convention

운동별 Presentation과 Compose UI는 다음 package convention을 사용한다.

```text
presentation/exercise/<exercise>/
ui/exercise/<exercise>/
```

예:

```text
presentation/exercise/squat/
ui/exercise/squat/
```

`<exercise>`에는 `squat`, `lunge`, `pushup`, `plank`를 사용한다.
해당 운동의 실제 Presentation 또는 UI 파일이 필요해질 때 package를 추가하며,
빈 package를 미리 만들지 않는다.

---

# 21. ExerciseType

지원 운동 종류:

```kotlin
enum class ExerciseType {
    SQUAT,
    LUNGE,
    PUSH_UP,
    PLANK
}
```

Android와 Backend의 API 값도 동일한 이름을 사용한다.

---

# 22. ExerciseAnalyzer

모든 운동 Analyzer는 공통 Interface를 구현한다.

목표 Contract:

```kotlin
interface ExerciseAnalyzer {

    val exerciseType: ExerciseType

    fun analyze(
        frame: PoseFrame
    ): FrameAnalysisResult

    fun reset()
}
```

Analyzer는 한 운동 Session 동안 상태를 유지하는 Stateful 객체이다.

---

# 23. Analyzer Lifecycle

원칙:

```text
운동 Session 시작
        ↓
Analyzer Instance 생성 또는 reset
        ↓
PoseFrame Sequence 분석
        ↓
운동 Session 종료
        ↓
ExerciseSessionSummary 생성
        ↓
Analyzer 폐기 또는 reset
```

한 운동 Session에 하나의 Analyzer Instance를 사용한다.

Analyzer State를 Global / Static으로 공유하지 않는다.

---

# 24. Analyzer Thread 정책

`ExerciseAnalyzer` 자체는 Thread-Safe를 목표로 하지 않는다.

하나의 운동 Session에서:

```text
하나의 Analysis Execution Path
```

를 통해 순차적으로 호출한다.

현재 CameraX ImageAnalysis가 사용하는 단일 Analyzer Executor와 같은
순차 실행 구조를 우선한다.

같은 Analyzer Instance의 `analyze()`를 여러 Thread에서 동시에 호출하지 않는다.

분석 결과를 Compose/UI State에 전달할 때는
Android Main Thread 규칙을 따른다.

---

# 25. reset() 규칙

`reset()`은 Analyzer를 새 운동 Session 시작이 가능한 상태로 되돌린다.

예:

```text
Phase 초기화

Repetition Count 초기화

Hold Duration 초기화

Previous Frame State 초기화

Timestamp 관련 내부 State 초기화
```

운동별 Analyzer Test에서 `reset()` 동작도 검증한다.

---

# 26. PoseTrackingStatus

Frame 수준에서 Pose 입력 품질을 나타낸다.

목표 구조:

```kotlin
enum class PoseTrackingStatus {
    NO_POSE,
    LOW_CONFIDENCE,
    TRACKING
}
```

의미:

```text
NO_POSE
→ 사람 또는 Pose 자체를 검출하지 못함

LOW_CONFIDENCE
→ Pose는 있으나 해당 운동 분석에 필요한 Landmark 품질이 부족함

TRACKING
→ 현재 Frame을 운동 분석에 사용할 수 있음
```

Session 완료 여부를 이 Enum에 넣지 않는다.

---

# 27. ExerciseSessionStatus

운동 Session의 Lifecycle을 나타낸다.

목표 예:

```kotlin
enum class ExerciseSessionStatus {
    IDLE,
    ACTIVE,
    COMPLETED,
    CANCELLED
}
```

이 상태는 Frame Pose Tracking 상태와 별개이다.

예:

```text
Session = ACTIVE

PoseTrackingStatus = LOW_CONFIDENCE
```

같은 조합이 가능하다.

---

# 28. ExercisePhase

운동별 Phase는 하나의 공통 Enum으로 통합하지 않는다.

공통 Marker Interface를 사용할 수 있다.

예:

```kotlin
interface ExercisePhase
```

각 운동:

```kotlin
enum class SquatPhase : ExercisePhase {
    READY,
    DESCENDING,
    BOTTOM,
    ASCENDING
}
```

```kotlin
enum class PlankPhase : ExercisePhase {
    READY,
    HOLDING
}
```

운동별 Phase 의미는 서로 독립적이다.

---

# 29. FrameAnalysisResult

한 PoseFrame을 분석한 실시간 결과를 나타낸다.

목표 구조:

```kotlin
data class FrameAnalysisResult(
    val exerciseType: ExerciseType,
    val timestampMs: Long,
    val trackingStatus: PoseTrackingStatus,
    val phase: ExercisePhase?,
    val repetitionCount: Int?,
    val holdDurationMs: Long?,
    val feedback: List<PostureFeedback>
)
```

이 Model은 실시간 UI와 운동 Session State 업데이트에 사용한다.

---

# 30. FrameAnalysisResult의 필드 의미

### repetitionCount

현재 Session에서 완료된 반복 횟수.

반복 운동:

```text
SQUAT
LUNGE
PUSH_UP
```

에서 사용한다.

Plank에서는:

```text
null
```

을 사용한다.

---

### holdDurationMs

현재 유효하게 유지한 시간.

주로:

```text
PLANK
```

에서 사용한다.

반복 운동에서는:

```text
null
```

을 사용한다.

---

### score

FrameAnalysisResult에는 최종 Score를 넣지 않는다.

Score는 Session 단위 결과로 취급한다.

---

# 31. ExerciseSessionSummary

운동 종료 후 한 Session의 최종 결과를 나타낸다.

목표 구조:

```kotlin
data class ExerciseSessionSummary(
    val exerciseType: ExerciseType,
    val startedAt: Instant,
    val endedAt: Instant,
    val durationMs: Long,
    val repetitionCount: Int?,
    val holdDurationMs: Long?,
    val score: Int?,
    val feedbackCodes: List<FeedbackCode>
)
```

`Instant` 사용 여부는 실제 Android / API 구현 시
현재 Project 환경과 Serialization 방식에 맞춰 확인할 수 있다.

중요한 계약은:

```text
실제 DateTime
→ UTC 기준

API
→ ISO-8601
```

이다.

---

# 32. 운동별 Session Summary 필드 규칙

| ExerciseType | repetitionCount | holdDurationMs |
|---|---|---|
| `SQUAT` | Required | `null` |
| `LUNGE` | Required | `null` |
| `PUSH_UP` | Required | `null` |
| `PLANK` | `null` | Required |

공통:

```text
durationMs
→ Required

score
→ 현재 Nullable

feedbackCodes
→ 필요 시 Empty List 허용
```

Plank에서 의미 없는 `repetitionCount = 0`을 강제로 사용하지 않는다.

반복 운동에서 의미 없는 `holdDurationMs = 0`을 강제로 사용하지 않는다.

---

# 33. Frame Result와 Session Summary 구분

다음처럼 구분한다.

```text
FrameAnalysisResult

목적:
실시간 분석 / UI 업데이트

Lifecycle:
매 Frame

포함:
현재 Phase
현재 Count
현재 Hold
현재 Feedback
Pose Tracking 상태
```

```text
ExerciseSessionSummary

목적:
운동 종료 결과 / 기록 저장

Lifecycle:
Session 종료 시 한 번

포함:
최종 Count 또는 Hold
Duration
Score
Summary Feedback
실제 시작 / 종료 시간
```

둘을 하나의 Model로 합치지 않는다.

---

# 34. PostureFeedback

실시간 자세 피드백의 Domain Model이다.

목표 구조:

```kotlin
data class PostureFeedback(
    val code: FeedbackCode,
    val severity: FeedbackSeverity,
    val target: BodyPart?
)
```

`messageKey`를 Domain의 필수 Source로 두지 않는다.

실제 사용자 문구는 UI에서:

```text
FeedbackCode
    ↓
Android String Resource
    ↓
사용자 표시 문구
```

형태로 매핑한다.

S-care v1에서 사용하는 초기 Feedback Metadata는 다음과 같다.

```kotlin
enum class FeedbackSeverity {
    WARNING,
    ERROR
}
```

```kotlin
enum class BodyPart {
    SHOULDER,
    ELBOW,
    HIP,
    KNEE,
    ANKLE,
    TORSO
}
```

`FeedbackSeverity`와 `BodyPart`는 현재 운동 분석에 필요한 최소 범위로 시작한다.

새로운 운동 판정에서 추가 값이 실제로 필요해지면
공통 Contract 변경 절차에 따라 확장한다.

`FeedbackCode`의 실제 운동별 목록은 이 단계에서 모두 확정하지 않는다.
각 운동 Analyzer 구현 시 필요한 Code를 정의하고 검증한다.

---

# 35. FeedbackCode

Analyzer가 생성하는 자세 오류의 안정적인 식별자이다.

예:

```text
KNEE_INWARD

HIP_TOO_LOW

HIP_TOO_HIGH

BODY_ALIGNMENT_ERROR
```

전체 목록을 공통 기반 단계에서 미리 모두 만들 필요는 없다.

각 운동 구현 시 필요한 Code를 추가하되
공통 Code 변경 절차를 따른다.

Backend에 저장할 경우에도 사용자 표시 문장 대신 Code를 저장한다.

공통 `FeedbackCode`는 운동별 Code가 구현할 수 있는
Interface로 정의한다.

```kotlin
interface FeedbackCode {
    val value: String
}
```

운동별 실제 Code는 해당 운동 Analyzer 구현 시 정의한다.

예:

```text
SquatFeedbackCode
LungeFeedbackCode
PushUpFeedbackCode
PlankFeedbackCode
```

각 Code의 `value`는 저장 및 외부 변환에 사용할 수 있는
안정적인 식별자이다.

예:

```text
SQUAT_INSUFFICIENT_DEPTH
PLANK_HIP_SAG
```

운동별 Code 전체 목록은 공통 기반 단계에서 미리 확정하지 않는다.

---

# 36. AngleCalculator

여러 운동에서 재사용하는 수학 계산을 담당한다.

예:

```text
3점 관절 각도

좌표 거리

필요한 기하 계산
```

S-care v1의 기본 관절 각도는
MediaPipe Pose의 정규화된 `x`, `y` 좌표를 사용하는
2D 각도로 계산한다.

`PosePoint.z`는 `PoseFrame`에 유지하지만,
현재 기본 관절 각도 계산에는 사용하지 않는다.

정규화 좌표의 x축과 y축은 실제 Source Image의
가로/세로 크기가 다를 수 있으므로,
각도 계산 전에 `sourceWidth`, `sourceHeight`를 반영한다.

개념적으로:

```text
pixelX = normalizedX * sourceWidth
pixelY = normalizedY * sourceHeight
```

형태로 보정한 뒤 3점 각도를 계산한다.

예:

```kotlin
val kneeAngle = AngleCalculator.calculateAngle(
    hip,
    knee,
    ankle,
    sourceWidth,
    sourceHeight
)
```

`sourceWidth`, `sourceHeight`는 `PoseFrame`의 정의와 동일하게
rotation이 적용된 후 실제 MediaPipe에 전달된 Source Image 크기를 사용한다.

AngleCalculator는 운동 의미를 판단하지 않는다.

금지:

```text
isGoodSquat()

isBadPlank()
```

운동 판정은 각 Analyzer가 담당한다.

2D 각도는 실제 3D 관절각과 동일한 값으로 간주하지 않으며,
Camera 시점과 Threshold 검증에 대한 제한은 #38을 따른다.

향후 필요하면 3D 계산을 별도 기능으로 추가할 수 있으며,
현재 기본 `calculateAngle()`의 의미를 임의로 3D로 변경하지 않는다.

---

# 37. Threshold Architecture

운동별 판정 기준은 각 운동 영역에서 관리한다.

```text
SquatThresholds

LungeThresholds

PushUpThresholds

PlankThresholds
```

Threshold는:

```text
Tuning Parameter
```

로 취급한다.

초기값을 사용할 수 있지만
실제 사용자 테스트 전까지 최종값으로 간주하지 않는다.

운동 Analyzer에 같은 숫자를 Magic Number로 반복하지 않는다.

---

# 38. Camera Perspective 제한

MediaPipe Pose의 Normalized 2D 좌표를 기반으로 계산하는 각도와 위치는
Camera 시점의 영향을 받을 수 있다.

특히:

```text
정면

측면

비스듬한 촬영
```

에 따라 같은 실제 자세도 좌표가 다르게 나타날 수 있다.

따라서 초기 Analyzer는 다음 원칙을 따른다.

```text
2D 각도를 절대적인 실제 3D 관절각으로 간주하지 않는다.

Camera 시점에 민감한 판정은 테스트를 통해 검증한다.

필요하면 사용자 촬영 가이드를 제공한다.

Threshold는 Camera 조건과 함께 검증한다.
```

---

# 39. Feature / UI Layer

목표 구조:

```text
feature/
├─ exercise/
│  ├─ ExerciseScreen.kt
│  ├─ ExerciseViewModel.kt
│  └─ ExerciseUiState.kt
│
├─ result/
├─ record/
└─ profile/
```

필요한 기능부터 점진적으로 생성한다.

빈 Layer 또는 빈 Class를 Architecture 이름만 보고 미리 생성하지 않는다.

---

## 현재 Records Root 연결

`MainActivity`는 `AppNavigationViewModel`과 기존 `ExerciseNavigationViewModel`을 유지하고
`ScareApp`에서 기존 core flow와 Records root surface를 선택한다.
App-level owner는 Root 선택만 관리하며 sessionEntry, goalDraft, result 및 운동 ViewModelStore는 복제하지 않는다.
Records 전환은 기존 HOME / SELECTION / MY이고 sessionEntry와 result가 없는 경우에만 허용한다.
DETAIL / GOAL_SETUP / SESSION / RESULT를 Root 전환으로 우회하지 않는다.

Production Records는 RecordsViewModel/ConnectedRecordsRootScreen에서 목록 전체 페이지와 상세 GET을 연결한다.
조회 성공 0건만 Empty이며 Error/Unauthenticated를 구분한다. 날짜·시간은 기기 로컬 시간대로 변환한다.
서버가 제공하지 않는 세트·자세 비율·목표는 생성하지 않으며, production 주간 분석 진입은 비활성이다.
Fixture 기반 Weekly UI 존재는 통계 API 연동을 뜻하지 않는다.

# 40. ViewModel 책임

ViewModel은 UI State와 운동 Session Lifecycle을 관리한다.

예:

```text
Session 시작

Analyzer 준비

FrameAnalysisResult 수신

ExerciseUiState 업데이트

Session 종료

ExerciseSessionSummary 생성

Repository 호출
```

ViewModel에서 MediaPipe 타입을 직접 처리하지 않는다.

---

# 41. Compose UI 책임

Compose UI는 State를 표시하고 사용자 Event를 전달한다.

다음 로직을 직접 구현하지 않는다.

```text
관절 각도 계산

Squat 판정

Push-up Rep Count

Plank Hold 판정

Database 접근

API 직접 호출
```

---

# 42. PoseOverlay

현재 `PoseOverlay`는 MediaPipe Result를 직접 사용하지 않고
`PoseFrame`을 입력으로 사용한다.

현재 구조:

```text
PoseLandmarkerResult
        ↓
PoseFrameMapper
        ↓
PoseFrame
        ↓
PoseOverlay
```

Overlay는 PoseFrame의 Canonical Coordinate를
현재 Preview의 Pixel Coordinate로 변환한다.

---

# 43. Data Layer

필요해질 때 다음 구조를 사용할 수 있다.

```text
data/
├─ remote/
├─ local/
├─ repository/
└─ mapper/
```

초기 공통 기반 단계에서 사용하지 않는 Layer를 미리 만들 필요는 없다.

---

# 44. Android ↔ Backend Boundary

Android에서 처리:

```text
Camera

Pose Detection

PoseFrame

Joint Metric

Exercise Phase

Repetition Count

Hold Duration

Realtime Feedback

Session Summary 생성
```

Backend에서 처리:

```text
Authentication

User

Exercise Record

Goal

Persistent Storage
```

서버에 다음 데이터를 지속적으로 전송하지 않는다.

```text
Raw Image

Video

Raw MediaPipe Result

PoseFrame Sequence

매 Frame Landmark
```

---

# 45. Backend 전송 흐름

```text
ExerciseAnalyzer
        ↓
FrameAnalysisResult
        ↓
Exercise Session
        ↓
ExerciseSessionSummary
        ↓
Mapper
        ↓
ExerciseRecordCreateRequest
        ↓
Backend API
```

Android 내부 Analysis Model을 그대로 API DTO로 사용하지 않는다.

---

# 46. Test Architecture

운동 Analyzer는 Camera 없이 테스트할 수 있어야 한다.

```text
PoseFrame Fixture
        ↓
ExerciseAnalyzer
        ↓
FrameAnalysisResult
        ↓
Assertion
```

Sequence Test:

```text
PoseFrame Sequence
        ↓
Analyzer
        ↓
Phase Transition
        ↓
Count / Hold 검증
```

Session Test:

```text
Frame Sequence
        ↓
Session 종료
        ↓
ExerciseSessionSummary
        ↓
Assertion
```

---

# 47. 공통 Test Fixture 규칙

Fixture는 Canonical Pose Coordinate를 사용한다.

Fixture가 필요로 하는 기본 정보:

```text
timestampMs

PoseLandmark

x

y

z

visibility

presence

sourceWidth

sourceHeight
```

실제 영상이나 개인 식별 정보는 저장하지 않는다.

Fixture 이름은 Scenario를 명확하게 표현한다.

예:

```text
squatReadyFrame

squatBottomFrame

normalSquatOneRepFrames

validPlankFrames

plankHipLowFrame
```

---

# 48. Plank 시간 Test

Plank의 Hold Duration Test는 실제 System Clock에 직접 의존하지 않는다.

Fixture의 Monotonic Timestamp를 사용한다.

예:

```text
Frame A: 1,000 ms

Frame B: 2,000 ms

Frame C: 3,000 ms
```

이렇게 하면 동일한 Test 결과를 반복할 수 있다.

---

# 49. Integration / Smoke Test

CameraX와 MediaPipe 자체는 실제 Android 환경에서 확인한다.

예:

```text
Camera Preview 정상 표시

Camera Permission

MediaPipe 33 Landmark 검출

Overlay Tracking

Rotation

FILL_CENTER Alignment

앱 종료 시 Resource 정리
```

Front Camera는 초기 필수 Smoke Test 범위에 포함하지 않는다.

---

# 50. 권장 최종 Package 구조

목표 구조:

```text
com.scare.app
│
├─ camera/
│
├─ pose/
│  ├─ PoseLandmarkerHelper.kt
│  ├─ PoseFrameMapper.kt
│  ├─ PoseFrame.kt
│  ├─ PosePoint.kt
│  └─ PoseLandmark.kt
│
├─ analysis/
│  │
│  ├─ common/
│  │  ├─ ExerciseType.kt
│  │  ├─ ExerciseAnalyzer.kt
│  │  ├─ ExercisePhase.kt
│  │  ├─ FrameAnalysisResult.kt
│  │  ├─ PoseTrackingStatus.kt
│  │  ├─ ExerciseSessionStatus.kt
│  │  ├─ ExerciseSessionSummary.kt
│  │  ├─ AngleCalculator.kt
│  │  ├─ PostureFeedback.kt
│  │  ├─ FeedbackCode.kt
│  │  ├─ FeedbackSeverity.kt
│  │  └─ BodyPart.kt
│  │
│  ├─ squat/
│  │  ├─ SquatAnalyzer.kt
│  │  ├─ SquatPhase.kt
│  │  └─ SquatThresholds.kt
│  │
│  ├─ lunge/
│  │  ├─ LungeAnalyzer.kt
│  │  ├─ LungePhase.kt
│  │  └─ LungeThresholds.kt
│  │
│  ├─ pushup/
│  │  ├─ PushUpAnalyzer.kt
│  │  ├─ PushUpPhase.kt
│  │  └─ PushUpThresholds.kt
│  │
│  └─ plank/
│     ├─ PlankAnalyzer.kt
│     ├─ PlankPhase.kt
│     └─ PlankThresholds.kt
│
├─ feature/
│  ├─ exercise/
│  ├─ result/
│  ├─ record/
│  └─ profile/
│
└─ data/
   ├─ remote/
   ├─ local/
   ├─ repository/
   └─ mapper/
```

이 트리는 초기 목표 구조 이력이며 실제 경로는 analysis/camera/pose/session/presentation/ui/data를 따른다. 빈 feature/ 또는 local/ 계층을 이름만 보고 생성하지 않는다.

---

# 51. Multi-module 정책

현재 Android Project는 단일 `app` Module을 유지한다.

초기 개발 단계에서 Multi-module Architecture를 도입하지 않는다.

실제 필요가 발생할 때만 검토한다.

---

# 52. 공통 Contract 변경 정책

다음 항목은 팀 공통 Contract이다.

```text
PoseLandmark

PosePoint

PoseFrame

PoseFrameMapper

ExerciseType

ExerciseAnalyzer

ExercisePhase

FrameAnalysisResult

PoseTrackingStatus

ExerciseSessionStatus

ExerciseSessionSummary

PostureFeedback

FeedbackCode
```

운동별 Feature Branch에서 필요하다는 이유만으로
공통 Contract를 임의로 변경하지 않는다.

필요한 경우 영향 범위를 먼저 검토한 뒤 별도 변경으로 처리한다.

---

# 53. 공통 기반 구현 순서

> 최초 구축 순서 이력이다. 공통 기반과 네 운동 Runtime/UI는 구현되어 있으며 현재 후속 순서는 [로드맵](development-roadmap.md)을 따른다.

운동별 병렬 개발을 시작하기 전에
다음 순서로 기반을 준비한다.

```text
1. PoseLandmark

2. PosePoint

3. PoseFrame

4. PoseFrameMapper

5. Pose Tracking 품질 정책

6. ExerciseType

7. ExercisePhase

8. PoseTrackingStatus

9. ExerciseSessionStatus

10. FrameAnalysisResult

11. ExerciseAnalyzer

12. PostureFeedback / FeedbackCode

13. AngleCalculator

14. ExerciseSessionSummary

15. 공통 PoseFrame Fixture

16. 공통 Unit Test

17. Camera → PoseFrame → Overlay 통합 확인
```

이 기반이 `main`에 병합된 후
운동별 Analyzer 병렬 개발을 시작한다.

---

# 54. 병렬 개발 이후 역할

공통 기반 완료 후:

```text
Android Core
→ Camera / Pose / Common Contract / Integration

Lower Body
→ Squat / Lunge

Upper Body / UI
→ Push-up / Plank / 관련 UI

Backend
→ Auth / User / Exercise Record
```

모든 운동 Analyzer는 동일한 PoseFrame과 공통 Contract를 사용한다.

---

# 55. Architecture 핵심 요약

```text
현재 구현과 목표 Architecture를 구분한다.

Rotation 보정 후 MediaPipe normalized coordinate를
Canonical Pose Coordinate로 사용한다.

Preview Crop / Mirror는 Analysis 좌표에 반영하지 않는다.

초기 운동 분석은 Back Camera를 기준으로 한다.

PoseFrame timestamp는 Monotonic Clock을 사용한다.

MediaPipe 타입은 Pose Layer 밖으로 노출하지 않는다.

FrameAnalysisResult와 ExerciseSessionSummary를 분리한다.

PoseTrackingStatus와 ExerciseSessionStatus를 분리한다.

운동별 Phase를 독립적으로 유지한다.

Plank를 반복 운동처럼 표현하지 않는다.

반복 운동은 repetitionCount를 사용한다.

Plank는 holdDurationMs를 사용한다.

FeedbackCode를 Domain의 기준으로 사용한다.

Score는 Session 결과에만 포함한다.

운동 영상과 Raw Pose Sequence를 서버에 저장하지 않는다.

운동 Analyzer는 한 Session당 하나의 Stateful Instance를 사용한다.

Analyzer는 동일 Instance에서 동시에 여러 Thread로 호출하지 않는다.

Camera 없이 Analyzer Unit Test가 가능해야 한다.

공통 Contract가 main에 병합된 뒤 운동별 병렬 개발을 시작한다.
```

---

# 56. 초기 자세 분석 설계 보충

> 아래 후보/도식은 최초 설계 이력이다. 현재 구현은 analysis/의 운동별 Phase·FeedbackCode·Threshold와 테스트를 따른다. 후보 이름을 현재 계약에 덮어쓰지 않는다.

이 절은 기존 `PoseFrame`, `ExerciseAnalyzer`, 운동별 Phase,
`FrameAnalysisResult`, `FeedbackCode` Contract를 대체하지 않는다.

공통 데이터 흐름, Analyzer 책임, Feedback 책임, Threshold 원칙은
각각 #5, #22, #34, #37을 따른다.

아래는 현재 코드의 Class 구조나 새로운 Interface Contract를 확정하지 않는
운동별 초기 자세 분석 방향이다.

운동별 Feature는 관절 각도, 관절 간 상대 위치, 신체 정렬,
시간에 따른 Landmark 좌표 변화를 조합하여 사용할 수 있다.

## 운동별 초기 분석 방향

### Squat

주요 Landmark:

```text
Shoulder

Hip

Knee

Ankle

좌우 Landmark 사용
```

주요 Feature:

```text
무릎 각도

골반 높이 변화

상체 기울기

무릎과 발목의 상대 위치

좌우 신체 차이
```

개념적 Movement 흐름:

```text
STANDING
        ↓
DESCENDING
        ↓
BOTTOM
        ↓
ASCENDING
        ↓
STANDING
        ↓
반복 완료
```

기존 Architecture의 `READY → DESCENDING → BOTTOM → ASCENDING` 예시는 유지한다.
위 STANDING/READY 도식은 초기 개념 이력이다. 현재 SquatPhase는 TOP/DESCENDING/BOTTOM/ASCENDING이며 실제 코드와 테스트를 따른다.

초기 Error Type 후보:

```text
SQUAT_INSUFFICIENT_DEPTH

SQUAT_EXCESSIVE_FORWARD_LEAN

SQUAT_KNEE_ALIGNMENT
```

### Lunge

주요 Landmark:

```text
Shoulder

Hip

Knee

Ankle

좌우 Landmark 사용
```

주요 Feature:

```text
앞다리 무릎 각도

뒷다리 무릎 각도

골반 위치 / 높이

상체 기울기

좌우 다리 위치
```

앞다리 구분을 고려한다.

```text
LEFT_LEG_FORWARD

RIGHT_LEG_FORWARD
```

개념적 Movement 흐름:

```text
READY
        ↓
DESCENDING
        ↓
BOTTOM
        ↓
ASCENDING
        ↓
READY
        ↓
반복 완료
```

초기 Error Type 후보:

```text
LUNGE_INSUFFICIENT_DEPTH

LUNGE_EXCESSIVE_FORWARD_LEAN

LUNGE_LEG_ALIGNMENT
```

### Push-up

주요 Landmark:

```text
Shoulder

Elbow

Wrist

Hip

Ankle

필요할 경우 Knee
```

주요 Feature:

```text
팔꿈치 각도

어깨 / 팔꿈치 / 손목 위치

어깨-골반-발목 정렬

골반 위치

몸통 정렬
```

개념적 Movement 흐름:

```text
UP
        ↓
DESCENDING
        ↓
DOWN
        ↓
ASCENDING
        ↓
UP
        ↓
반복 완료
```

초기 Error Type 후보:

```text
PUSHUP_INSUFFICIENT_DEPTH

PUSHUP_HIP_SAG

PUSHUP_HIP_RAISED
```

### Plank

Plank는 반복 횟수보다 자세 유지 시간을 기준으로 분석한다.

주요 Landmark:

```text
Shoulder

Hip

Ankle

필요할 경우 Elbow / Knee
```

주요 Feature:

```text
어깨-골반-발목 정렬

골반 위치

몸통 정렬
```

기본 처리:

```text
플랭크 자세 진입
        ↓
몸통 정렬 분석
        ↓
정상 자세 유지 시간 측정 / 오류 상태 추적
```

초기 Error Type 후보:

```text
PLANK_HIP_SAG

PLANK_HIP_RAISED

PLANK_BODY_ALIGNMENT
```

위 Error Type들은 최종 확정 목록이 아닌 초기 분석 대상 후보이다.
아래 Movement 흐름의 State / Phase 이름도 확정 Enum이 아니다.
실제 기준은 구현 및 MediaPipe Pose 테스트 결과에 따라 추가, 삭제,
세분화 또는 확정할 수 있다.

---

# 57. 반복 운동 Session 기반 (PR 1)

`com.scare.app.session`은 SQUAT / LUNGE / PUSH_UP의 순수 Kotlin 세션 관리 영역이다.
기존 Analyzer, FrameAnalysisResult, ExerciseSessionStatus, ExerciseSessionSummary는 변경하지 않는다.
현재는 WorkoutSessionRuntime과 운동별 ViewModel이 Controller에 사용자 이벤트와 분석 결과를 전달한다.

- `RepetitionWorkoutGoal`: 시작 전에 정한 양수 횟수·세트, Int 범위 내 전체 목표.
- `WorkoutSessionController`: 목표 상한, 세트 전이, 일시정지, 종료·저장 선택 관리.
- `WorkoutSessionState`: 조회 시점의 불변 스냅샷. 완료 세트 목록은 방어적 복사한다.
- `WorkoutSaveCandidate`: 저장 선택 순간의 불변 결과. 후보 ID와 저장 요청 ID를 구분한다.
- `WorkoutSessionOutcome`: 목표 완료 / 중간 저장 성공 / 기록 폐기의 최종 결과.
- `SessionClock`: UTC Instant와 비음수 monotonic 밀리초를 각각 제공한다.

Controller와 Analyzer 호출, 사용자 이벤트는 같은 순차 실행 경로에서 직렬화한다.
Controller는 Analyzer, CameraX, MediaPipe, Compose, 네트워크 및 영구 저장을 소유하지 않는다.

## 집계와 준비 경계

전체 인정 횟수 = 완료 세트 목록의 합계 + 현재 미완료 세트 횟수.
세트 완료 시 현재 횟수를 완료 목록으로 이동하고 0으로 만든다.
마지막 세트 전까지 RESTING에서 수동 다음 세트 요청을 기다린다.
완료 이벤트는 해당 전이 반환값에만 포함하며 상태 조회로 재발행하지 않는다.

최초 시작·재개·다음 세트·저장 실패 복귀는 새 측정 구간에서 준비한다.
`WorkoutAnalysisResult`의 구간 ID와 순번은 분석 입력 시점에 부여해야 한다.
순번은 비동기 운동 분석 입력을 수락할 때 부여하며 동일 구간의 전달 누락은 허용한다.
입력이 Analyzer 호출까지 도달하지 못하거나 결과가 전달되지 않으면 순번이 비어 있을 수 있다.
순번 차이는 그 사이 Analyzer 호출 수를 검증하기 위한 보수적 상한으로 사용한다.
누적값 감소·입력 순번 차이를 초과하는 증가는 집계를 보존하고 재준비한다.
추적 실패 호출 자체는 횟수를 늘리지 않지만 누락된 이전 호출의 누적값은 전달할 수 있다.

준비 종료에는 TRACKING, 운동별 TOP phase, 동일 구간·순번·timestamp·운동의
`WorkoutTopEvidence`가 모두 필요하다. 증거는 같은 프레임의 실제 TOP 조건 충족을 의미한다.
특히 런지의 phase=TOP만으로 실제 양 무릎 TOP을 보장하지 않는다.
준비 결과 누적값은 기준점으로만 사용하며 이전 부분 동작 완성을 집계하지 않는다.
같은 프레임의 PoseFrame 증거 생성과 이전 입력 차단은 아래 Runtime 경계를 따른다.

### 카메라 입력 출처와 Runtime 소유권

FrameAnalyzer는 Bitmap 변환 전에 PoseLandmarkerHelper.captureInput을 호출한다.
설정된 workoutInputProvider는 Runtime의 현재 세션 owner UUID, 측정 구간,
입력 순번, timestamp를 불변 PoseInputToken으로 반환한다.
순번은 운동 분석을 위해 받아들인 입력마다 증가하며 콜백 누락은 빈 순번으로 남는다.
이는 Controller의 호출 간 최대 증가량 검증에 보수적인 상한을 제공한다.

PoseInputTracker는 실제 detectAsync 제출 timestamp와 원래 메타데이터를 연결한다.
동일 / 역순 / 음수 timestamp 제출은 거부한다. MediaPipe 결과 timestamp로 원래 입력만 조회하며
현재 세션 정보로 재태깅하지 않는다. 누락 콜백을 위해 최대 64개로 제한한다.
중복·미확인·퇴출된 결과는 운동 token을 받지 못해 집계되지 않는다.
FrameAnalyzer의 변환·제출 실패도 ImageProxy의 finally close를 유지한다.

Runtime은 owner, 구간, 발급한 token 원본, 순번 및 timestamp를 Analyzer 호출 전에 검증한다.
중복·역순·이전 세션·이전 구간 입력은 Analyzer 상태도 변경하지 않는다.
Runtime의 분석 / 사용자 이벤트 / 저장 결과 / close는 동일 모니터로 직렬화한다.
ViewModel의 UI 상태·사용자 이벤트는 메인 스레드 소유이며 결과 콜백은 메인으로 전달한다.
ViewModel 종료는 대기 token을 폐기하고 늦은 콜백을 무시한다.
ACTIVE 또는 저장 충돌 세션을 새 설정이나 reset으로 우회하지 못한다.

### 운동별 TOP 준비

RepetitionAnalyzerBinding 팩토리는 Analyzer와 실제 TOP 준비 판정에 같은 threshold·품질 객체를 사용한다.
스쿼트는 무릎, 푸시업은 팔꿈치, 런지는 양 무릎의 실제 각도를 공통 AngleCalculator로 확인한다.
추적 품질과 운동별 TOP phase도 동시에 요구한다.
스쿼트·푸시업은 Analyzer가 선택 측을 소유하므로 선택 정책을 복제하지 않고,
TRACKING + TOP 결과와 같은 프레임의 추적 가능한 측 실제 각도를 함께 확인한다.
런지는 TOP phase가 남아 있어도 양 무릎이 실제 TOP이 아니면 준비를 통과하지 못한다.

런지·푸시업의 기존 수치 오차 허용값 1e-4는 준비 판정에도 맞춘다.
기존 private 상수를 변경·노출하지 않으며 커스텀 threshold와 TOP 경계의 회귀 테스트를 둔다.
향후 Analyzer의 오차 허용 방식이 바뀌면 Binding 경계 테스트와 함께 검토해야 한다.

일시정지·휴식·종료 확인·저장 대기에는 workout token 발급 / Analyzer 호출을 중단한다.
미리보기용 MediaPipe 분석과 Overlay는 유지한다. 재개·다음 세트·저장 실패 복귀는
새 구간의 실제 TOP 결과를 기준점으로 삼아 이전 부분 반복의 완성을 인정하지 않는다.

## 시간과 저장 실패 A안

`start()`에서 UTC 시작 시각과 monotonic 시작값을 기록한다.
최초 준비·일시정지·자유 휴식·종료 확인·저장 대기·실패 후 선택 대기는 전체 경과에 포함한다.
PoseFrame timestamp나 UTC 차이로 durationMs를 계산하지 않는다.
종료 후보의 시간은 고정하되, 종료 전 현재 세션 경과 시간은 계속 증가한다.
저장 성공은 후보의 종료 시각·durationMs로 최종 확정한다.
저장 실패 후 운동으로 돌아가면 최초 시작점을 유지하고 대기 시간도 포함한다.

저장 상태는 IN_FLIGHT / SAVED / NOT_SAVED_CONFIRMED / OUTCOME_UNKNOWN이며
시도 전에는 null이다. 저장 선택만으로 FINISHED가 되지 않는다.
미저장 확정 후 SAVE_FAILED_AWAITING_CHOICE에서 사용자의 선택을 기다린다.
다시 저장은 동일 후보·새 요청 ID, 운동 복귀는 후보 무효화 후 기존 진행값 보존이다.
측정 복귀는 새 PREPARING, 정지는 PAUSED, 휴식은 RESTING,
기존 준비는 원래 준비 원인의 새 PREPARING으로 돌아간다.
OUTCOME_UNKNOWN은 운동 복귀·후보 폐기·새 요청 ID를 차단한다.
동일 요청의 안전한 재시도·확인에 필요한 식별자만 제공하며 실제 통신은 하지 않는다.

최종 실패 요청이 이후 성공하는 상충 결과는 이전 후보라도 감지하여
CONTRACT_VIOLATION으로 집계를 차단한다. 이미 확정된 종료 스냅샷은 바꾸지 않는다.
기록 폐기는 별도 재확인 후 종료하고 저장 요청을 만들지 않는다.
Lifecycle 매핑은 목표 완료=COMPLETED, 중간 저장 성공·폐기=CANCELLED이며
저장 여부는 세션 전용 종료 사유로 구분한다. 정상 목표 완료는 서버 저장 성공을 뜻하지 않는다.

## 후속 검토 경계

Backend에는 현재 owner/candidate 중복 방지가 구현되어 있다. 최종 미저장 보장·결과 확인·중간 종료 표현의 공동 계약은 추가 검토가 필요하다.
타임아웃·일반 오류를 미저장 확정으로 변환하지 않는다.
UTC 후퇴 시 관측 Instant를 임의 보정하지 않으며 API 시간 유효성 처리는 후속 검토한다.
앱 백그라운드·프로세스 종료 복원·실제 Android 시계·플랭크 경계 처리는 PR 1에 포함하지 않는다.

## 자세 측정값 추출과 인수인계

Android의 운동 Runtime은 Analyzer의 기존 계산에서 얻은 각도를 인정 실적과 연결한다. 반복 운동은 세트·반복별로, 플랭크는 완료 세트별로 측정 요약을 고정한다. 측정값의 저장 시점, JSON 필드와 누락 표현, 새 운동 추가 기준은 팀 내부 인수인계 자료에 정리한다.

# Plank Setup 및 목표 세션

- Plank는 Detail → PLANK_SETUP → 검증된 Start → Session 순서다. Setup/Custom 미리보기에서는 운동 owner나 Camera를 생성하지 않는다.
- `PlankWorkoutGoal`은 세트별 양수 유지 시간(ms)과 양수 세트 수를 가지며 전체 목표의 Long overflow를 거부한다.
- 시작 시 `PlankSessionConfig`의 goal과 thresholds를 entry에 고정한다. 기본 기준은 기존 `PlankThresholds.INITIAL`이며 Analyzer 알고리즘과 기본 상수는 변경하지 않는다.
- Runtime의 `acceptedHoldDurationMs`는 완료 세트와 현재 미완료 세트의 전체 인정 시간이다. 현재 세트와 완료 세트 기록을 별도로 제공한다.
- 유효 구간의 첫 frame은 baseline이다. WARNING은 인정하고 ERROR/tracking loss/pause gap은 제외한다. 세트 목표에서 cap하고 초과 시간을 다음 세트로 넘기지 않는다.
- 세트 완료 시 segment와 pending input을 닫는다. 마지막 세트 이전에는 RESTING, 수동 START_NEXT_SET 후 새 segment와 baseline을 요구한다.
- 마지막 목표 세트 완료는 COMPLETED/FINISHED와 불변 Plank outcome을 생성한다. Result handoff는 owner를 정리하기 전에 hold/sets/session duration을 캡처한다.
- 기존 goal 없는 Plank Runtime/configure 호출은 호환성을 위해 유지하지만 Production navigation은 반드시 goal이 있는 entry config로 시작한다.
- Easy/Strict 수치와 Custom sensitivity → threshold 매핑은 미확정이다. Custom 적용은 사용자 결정으로 보류하며 UI는 적용 불가 미리보기만 제공한다. Custom 민감도에 따른 TTS 재안내 정책 및 Plank partial save/persistence는 구현하지 않는다.

# Live UX v2 및 Android 음성 코칭

- Live presentation은 390×844 기본 글꼴 portrait에서 스크롤 없이 Camera / Coaching / 핵심 metric 3개 / 조작 버튼을 배치한다. 작은 화면·큰 글꼴에서는 접근성을 위해 스크롤 fallback을 사용한다.
- PREPARING/MEASURING은 호출자가 제공한 실제 Camera slot을 사용하며 PAUSED/RESTING/종료 확인/저장 상태는 state panel을 표시한다. Analyzer, Camera/Pose provenance 및 Runtime 상태 전이는 변경하지 않는다.
- 빈 feedback은 좋은 자세의 근거가 아니다. MEASURING + TRACKING + feedback 없음은 중립적 분석 중 표현을 유지한다.
- 시각 코칭과 TTS는 동일한 FeedbackCode resource 매핑을 사용한다. ERROR 우선·동일 severity의 원래 순서로 대표 feedback 하나를 선택하며 알 수 없는 대표 code는 발화하지 않는다.
- Android TextToSpeech는 Live composition이 application Context로 소유한다. 한국어 초기화/언어 지원/발화 실패는 unavailable 표시로 격리하며 운동 진행을 막지 않는다. Live 제거 시 stop/shutdown하고 ViewModel에는 Android 음성 자원을 보관하지 않는다.
- 같은 code/severity는 frame 또는 duration refresh마다 재발화하지 않는다. 새 Live speech 자원을 생성하거나 복원할 때 현재 전달된 analysis evidence를 barrier로 삼으며, 그 이후 새 frame 전에는 발화하지 않는다. 저장된 과거 barrier만으로 새 증거를 판단하지 않는다. pause/rest/exit/save/finish, tracking loss 및 background에서 발화를 중지한다.
- 각 운동 UiState는 수락된 분석 결과의 timestamp를 그대로 제공한다. 시작 시각·측정 구간·분석 timestamp의 조합을 새 분석 증거 식별에만 사용하며 세션 경과 시간과 혼합하지 않는다. 재개/background 복귀에서는 새 실제 분석 frame 전 오래된 코칭을 발화하지 않는다.
- 동일 오류의 시간 기반 반복 안내 cooldown 숫자는 TBD다. Figma/기존 계약에 수치 근거가 없으므로 임의 시간 값을 적용하지 않는다. 마이크 권한·새 외부 의존성·음성 설정 영구 저장은 추가하지 않는다.

## Android Workout Record adapter (현재 Backend 구현 대응)

- `data/remote`는 HTTPS 주소와 `AccessTokenProvider`를 주입받는다. 플랫폼 HTTP 연결과 Gson DTO를 사용하며 IO dispatcher에서 실행한다. 주소·토큰 기본값, 인증 로그, 전역 cleartext 허용은 없다.
- `ExerciseRecordMapper`는 Session Summary를 wire DTO로 변환한다. 반복 인정 횟수와 Plank accepted hold를 사용하며 duration은 별도다. score=null, feedbackCodes=[]를 유지한다. Pose/Frame 데이터는 전송하지 않는다.
- `RecordSaveSnapshot`은 불변 payload와 candidate ID를 보존한다. 중간 저장은 Controller 후보 ID를 재사용하고, 정상 완료는 Result handoff에서 한 번 생성해 운동 owner 정리와 분리한다. Controller/Plank 완료 의미는 변경하지 않는다.
- `ExerciseRecordRepository`는 create/list/detail을 지원한다. X-Candidate-Id는 candidate ID이며 request ID가 아니다. 정상 201 응답도 payload 일치 여부를 확인한 뒤 성공으로 처리한다. 이전 불명확 요청 뒤의 거절은 최종 미저장으로 승격하지 않는다.
- Repository의 후보 이력은 메모리 범위다. 같은 인스턴스를 유지해야 하며 재생성·프로세스 복원에 대한 영구 보장으로 사용하지 않는다. 토큰이 변경되면 보수적으로 같은 후보 전송을 차단한다. 계정 식별·refresh 연계 정책은 별도 계약이다.
- `WorkoutRecordSaveAdapter`는 기존 trusted result 경로를 호출한다. 409/로컬 payload 충돌/인증 문맥 변경은 독립 결과로 반환하며 Controller의 SAVED/NOT_SAVED_CONFIRMED로 위장하지 않는다. Controller에 서버 409 충돌 및 결과 확인 UX 계약이 없으므로 Live 저장 버튼은 아직 비활성이다.
- `CompletedRecordPersistence`는 선택적으로 Navigation에 주입한다. Result handoff는 로컬 완료 값과 서버 결과를 분리한다. MainActivity의 Auth/App owner가 유효한 HTTPS 설정에서 같은 Auth 공급자와 persistence를 주입한다. 주소가 없으면 실제 저장을 수행하지 않는다.
- 조회 결과는 서버 제공 필드만 `StoredExerciseRecord`로 매핑한다. 현재 calendar/detail GET은 연결되어 기기 로컬 시간대로 표시한다. 없는 세트 상세·자세 비율은 숨기고 weekly 서비스는 연결하지 않는다. 이 절은 현재 구현 설명이며 API 문서의 TBD/PROVISIONAL을 FIXED로 변경하지 않는다.

- Result 화면은 별도 CompletedRecordSaveUiState와 재시도 callback만 받는다. 저장 중/성공/인증 필요/충돌에서는 재시도를 제공하지 않으며, 결과 불명확 재확인은 동일한 불변 후보를 사용한다. 서버 저장 여부가 로컬 완료 metric을 바꾸지 않는다. 정상 완료의 authenticated 경로는 실제 저장 상태를 표시하며, persistence 미주입 경계는 저장 미지원 안내를 유지한다.

## Android Auth/App wiring (현재 구현, in-memory)

- Public Auth는 별도 AuthApi/AuthHttpsTransport로 send-code, verify-code, signup, login만 호출한다. Record ApiClient의 Bearer 필수·경로 제한은 유지한다. HTTPS root URL만 허용하며 redirect와 요청/응답 credential 로그는 없다.
- MainActivity의 ViewModelStore가 AppIntegrationViewModel을 보유한다. 이 owner의 AuthSession/AuthRepository/ExerciseRecordRepository/CompletedRecordPersistence는 recomposition과 Activity recreation 때 재생성하지 않는다. 프로세스 종료 후 복원/영구 토큰 저장은 구현하지 않는다.
- AuthRoot는 유효한 login 200 응답의 nonblank access/refresh token 및 Bearer 형식을 확인한 뒤에만 ScareApp을 표시한다. Signup 201은 Login 복귀이며 자동 인증하지 않는다. 현재 이메일의 인증 여부와 요청 revision을 검증하고 이메일 수정 뒤의 늦은 인증 응답을 무시한다. 비밀번호·토큰은 AuthUiState/SavedState에 포함하지 않는다.
- AuthSession은 기존 AccessTokenProvider다. 같은 Record Repository와 CompletedRecordPersistence가 ExerciseNavigationViewModel에 주입되어 네 운동의 정상 완료 Result 저장을 활성화한다. 후보/불변 payload/UNKNOWN/계정 fingerprint 보호는 기존 구현을 그대로 사용한다.
- Live SAVE_AND_EXIT는 여전히 비활성이다. Records Calendar/Detail은 같은 인증 세션의 Repository로 실제 GET을 연결하며 미제공 지표는 채우지 않는다.
- Backend 주소는 Gradle property 또는 환경변수 SCARE_BACKEND_BASE_URL로 주입하며 기본값은 빈 문자열이다. 유효한 HTTPS 주소가 없으면 Auth는 설정 불가 상태이고 Home/서버 저장 성공을 만들지 않는다. 실제 Backend E2E에는 별도의 접근 가능한 HTTPS endpoint가 필요하다.
- 현재 logout/비밀번호 변경/탈퇴는 후속 연동되어 있다. 자동 refresh·디스크 인증 복원은 없으며 API 문서의 공동 승인 TBD를 구현 존재만으로 확정하지 않는다. 기존 Backend 구현 대응과 팀 공통 계약 상태를 구분한다.


## Android TTS Voice Coaching v1 (기기 설정)

- data/settings/VoiceCoachingSettings는 순차 IO 작업으로 기기 설정을 읽고 저장한다. AndroidVoiceCoachingSettings는 application Context와 MODE_PRIVATE SharedPreferences를 사용하며 새 토큰 저장소나 계정 설정은 만들지 않는다.
- 네 운동의 기존 ExerciseLiveContent가 같은 설정을 사용한다. 사용자 설정과 엔진 INITIALIZING/READY/QUEUED/SPEAKING/UNAVAILABLE 상태를 구분한다. QUEUED는 실제 onStart 전 상태이며 성공적인 합성/청취를 의미하지 않는다.
- LiveSpeech는 OFF/비측정/비추적/백그라운드에서 음성을 차단하고 stop한다. 같은 오류는 논리적으로 중복 억제하며 준비·재개·ON 직후에는 새 유효 프레임을 기다린다. 발화 완료 후에도 그때의 최신 피드백만 검토한다.
- 기존 Live v2 절의 영구 저장 미포함은 당시 범위이며, 이번 요청으로 기기별 음성 선택만 영구 저장한다. 반복 타이머나 새 자세 판정은 추가하지 않는다.


# 루틴 확장 경계 (요구 DECIDED / 제품 연결 PLANNED)

> 아래는 초기 확장 방향이다. 서버 routine/routineexecution과 Android 순수 Domain의 현재 구현은 후속 2026-11-11 절과 구현 현황을 따른다.

공식 정책은 [R01~R35](routine-requirements.md)에만 관리한다.
향후 흐름은 루틴 선택/편집 → 실행 시점 불변 스냅샷 → 현재 항목 → 기존 운동별 Session/Runtime → 항목 결과 → 서버 체크포인트다.
Camera/Pose/Analyzer는 계속 Android 내부에 두고 루틴은 순서·건너뛰기·부분 수행·실행 소유권을 관리한다.
같은 종목의 여러 항목을 종목명으로 합치지 않으며 기존 Session 상태 enum에 루틴 전체 상태를 혼합하지 않는다.

Android는 화면·Session 연결·계정별 임시 보관/재시도를, Backend는 계정 루틴·실행 권한·서버 상태·멱등성을,
DB는 ERD·무결성·영속 저장·Migration을 담당한다. 정확한 클래스·DTO·테이블·상태 이름은 공동 검토(TBD)다.
오프라인/백그라운드 동기화·이어 실행·기기 전환은 현재 미구현이다.
루틴 중단 시간과 개별 Session durationMs를 혼용하지 않는다.

유료 AI Coach/Premium은 제품 범위에 포함하되 DEFERRED/TBD다. 기존 TTS는 실제 분석 코드의 문구를 읽는 기기 기능이며
생성형 AI 코치·추천·식단 분석·구독 결제의 구현 근거가 아니다.


# Android 루틴 Domain 1단계 (2026-11-11)

`com.scare.app.routine`은 Android framework/Compose/Camera/네트워크에 의존하지 않는다.
RoutineTemplate/RoutineDefinition은 서버의 정의 값, RoutineExecutionSnapshot은 서버가 발급한 실행 항목과 시작 목표의 불변 값이다.
ExerciseType/RepetitionWorkoutGoal/PlankWorkoutGoal을 재사용하며 동일 종목 항목도 routineItemId/executionItemId로 분리한다.
진행률과 달성률은 항목 상태에서 계산하고 서버 카운터를 입력하면 일치를 검증한다. 0개 실행은 거부한다.

RoutineExecutionTracker는 로컬 명령 대기와 서버 확정 RoutineExecution을 분리한다.
START/세트/완료/건너뛰기/부분 수행/중단/재개/중도 종료/FINISH는 검증된 명령으로 표현하며,
전송 요청 자체로 실행 상태를 바꾸지 않는다. 영수증의 commandId/executionId/acceptedRevision/authorityVersion과 스냅샷·기존 실적을 검증한다.
목표 마지막 세트만으로 항목/루틴을 자동 완료하거나 다음 운동을 시작하지 않는다.
결과 불명확은 같은 명령 identity로 재시도할 수 있게 보관하고 새 진행을 차단한다. 거절 확인은 신뢰된 Repository 입력이지 일반 timeout 분류가 아니다.

권한은 서버 조회 상태를 읽었다고 복원되지 않는다. 최신 권한 확인 handle의 응답만 활성화하며 invalidate 이후 늦은 응답은 무시한다.
Tracker는 한 계정/한 실행의 메모리 owner로 사용해야 한다. 실제 인증/계정 전환 및 영속 복원은 후속 Presentation/Repository 책임이다.
실행 시간은 서버가 확인한 TimeSegment.elapsedMs의 합이며, UTC/포즈 timestamp로 새 누적값을 만들지 않는다.
재개는 새 시간 구간과 새 attempt가 필요하고 이전 부분 세트는 과거 attempt에만 보존한다.

`presentation/exercise/session/RoutineSessionReports.kt`는 기존 outcome을 Domain 보고로 변환하는 순수 bridge다.
기존 Controller/Runtime/Navigation/Live/TTS를 변경하거나 새 Session을 생성하지 않는다.
보고 값은 로컬 인정 실적이며 저장 성공이 아니다. 실제 DTO/TimeReport/서버 권한 키/기록 저장 연결은 아직 없다.
Backend의 루틴 명령이 개별 기록을 생성하므로 기존 standalone POST와 중복 실행하지 않는 계약이 다음 단계에 필요하다.
서버 목표 초과 실적 허용과 Android cap 차이는 [현재 현황](current-implementation-status.md)에 남기며 정책/서버 코드는 바꾸지 않는다.


## 루틴 명령과 승인 상태의 경계

아래는 전송 의도 검증과 서버 응답 투영이며 로컬에서 미리 성공 상태로 전이하지 않는다.

| 의도 | 허용 조건 | 일치하는 승인 응답의 의미 |
|---|---|---|
| START_ITEM | 현재 WAITING 또는 닫힌 과거 attempt만 있는 IN_PROGRESS | 새 attempt로 IN_PROGRESS, 과거 세트 이월 없음 |
| CHECKPOINT_SET | 현재 열린 attempt, 순서·목표·유형 검증 | 세트 반영, 항목 진행률/달성률 증가 없음 |
| COMPLETE_ITEM | 실제 목표 완료 보고 | 항목 COMPLETED, 다음 항목은 자동 시작하지 않음 |
| PARTIAL_ITEM | 열린 attempt의 미달 보고 | 항목 PARTIAL, 진행률만 증가 |
| SKIP_ITEM | 시작 전 WAITING | SKIPPED, attempt/개별 기록 생성 없음 |
| SUSPEND | RUNNING | SUSPENDED, 열린 attempt는 기록으로 닫되 미달 항목은 IN_PROGRESS 유지 |
| RESUME | SUSPENDED | RUNNING + 새 시간 구간, 운동은 새 START_ITEM 대기 |
| ABORT | RUNNING/SUSPENDED | ABORTED, 기존 실적 보존, 미시작 항목은 WAITING 유지 |
| FINISH | RUNNING이고 모든 항목 처리됨 | 전부 목표 달성이면 COMPLETED, 그 외 PARTIALLY_COMPLETED |

startKey/commandId는 호출자가 제공하는 요청 식별자이며 executionId/executionItemId와 혼용하지 않는다.
실제 HTTP TimeReport/권한 키를 넣는 wire DTO는 다음 API 연결 단계의 책임이다.
