# S-care Development Guidelines

이 문서는 S-care 프로젝트의 실제 코드 작성 규칙을 정의한다.

Architecture와 공통 Contract는 `docs/architecture.md`,
Git 협업 방식은 `docs/git-workflow.md`,
Android ↔ Backend 계약은 `docs/api-contract.md`를 따른다.

이 문서는 Android 담당별 개발 안내, Kotlin/Compose 작성 방식,
분석 코드 구조 및 테스트 기준을 다룬다.

## Android 환경 및 실행

| 항목 | 설정 |
| --- | --- |
| Android Studio | Quail 4 \| 2026.1.4 |
| Language | Kotlin |
| UI Framework | Jetpack Compose |
| Package Name | `com.scare.app` |
| Minimum SDK | API 24 (Android 7.0) |
| Build Configuration | Kotlin DSL |

### Gradle / JVM

| 항목 | 설정 |
| --- | --- |
| Gradle | Wrapper |
| Gradle JVM Criteria | Java 25 |
| JVM 설정 파일 | `android/gradle/gradle-daemon-jvm.properties` |

### Recommended Emulator

| 항목 | 설정 |
| --- | --- |
| Device | Pixel 8 |
| Android Version | Android 16 |
| API Level | 36 |
| System Image | Google Play x86_64 |

> Android Virtual Device(AVD)는 각 개발자가 Android Studio에서 직접 생성합니다.

Android Studio에서 저장소의 `android/` 폴더를 열고 Gradle Sync를 완료한 뒤 실행 구성 `app`을 선택한다. Android Studio 실행 JVM과 Gradle Daemon JVM은 다를 수 있다. Gradle 설정은 [JVM Criteria](../android/gradle/gradle-daemon-jvm.properties)와 [app 빌드 설정](../android/app/build.gradle.kts)을 기준으로 확인한다.

### Android 빌드와 검증

`android/`에서 다음 작업을 실행한다.

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

macOS·Linux에서는 `./gradlew`에 같은 작업을 전달한다. 전체 JVM 변형을 검증할 때는 Gradle `test`를 사용한다. 빌드가 실패하면 오류 메시지와 Gradle·JDK 설정을 먼저 확인한다.

카메라 또는 MediaPipe 변경은 에뮬레이터나 실제 기기에서 권한, 미리보기, ImageAnalysis, 33개 관절 검출, 오버레이 정렬, 회전, 리소스 정리를 확인한다. 에뮬레이터에서는 카메라 소스와 웹캠 연결을 먼저 확인한다. 운동 분석기와 세션 경계의 자동 검증은 아래 [Analyzer 테스트 규칙](#40-analyzer-test-규칙)을 따른다.

## Android 담당별 안내

담당 범위와 공통 계약 변경 승인 기준은 [AGENTS.md](../AGENTS.md)를 따른다.

| 영역 | 작업 기준 |
|---|---|
| Android Core·통합 | 카메라 입력, 포즈 변환, 화면 탐색과 공통 UI를 연결한다. 좌표계·미러링·결과 출처는 [아키텍처](architecture.md)의 규칙을 따른다. |
| 하체 운동 | 스쿼트·런지의 필수 관절, 동작 단계, 반복 인정과 자세 피드백을 운동별 테스트로 검증한다. |
| 상체 운동·UI | 푸시업의 반복 흐름과 플랭크의 인정 유지 시간을 각 운동의 규칙으로 검증한다. 화면에는 확정된 실적과 실제 측정값을 표시한다. |

검증은 [Android 빌드와 검증](#android-빌드와-검증) 및 운동별 테스트 기준을 따른다. 음성 안내를 확인한 기기와 범위는 자동 테스트 결과와 구분해 기록한다.

---

# 1. 기본 개발 원칙

다음 원칙을 따른다.

```text
하나의 Class는 가능한 한 하나의 주요 책임을 가진다.

공통 계산과 운동별 판정을 분리한다.

Camera / MediaPipe 구현과 운동 Analyzer를 분리한다.

실시간 Frame 분석과 Session 최종 결과를 분리한다.

UI와 운동 분석 로직을 분리한다.

현재 필요한 구조만 구현한다.

사용하지 않는 Layer나 Interface를 미리 만들지 않는다.

기능과 관계없는 대규모 Refactoring을 함께 하지 않는다.
```

---

# 2. Package Naming

Package는 모두 소문자를 사용한다.

권장:

```text
com.scare.app.camera
com.scare.app.pose
com.scare.app.analysis.common
com.scare.app.analysis.squat
com.scare.app.analysis.lunge
com.scare.app.analysis.pushup
com.scare.app.analysis.plank
com.scare.app.presentation.exercise.squat
com.scare.app.presentation.exercise.lunge
com.scare.app.presentation.exercise.pushup
com.scare.app.presentation.exercise.plank
com.scare.app.ui.exercise.squat
com.scare.app.ui.exercise.lunge
com.scare.app.ui.exercise.pushup
com.scare.app.ui.exercise.plank
com.scare.app.feature.exercise
com.scare.app.data.repository
```

지양:

```text
com.scare.app.Camera
com.scare.app.analysis.Squat
```

Package 구조는 `docs/architecture.md`를 기준으로 한다.

---

# 3. Class / Interface / Enum Naming

다음 Naming Convention을 사용한다.

```text
Class       → PascalCase
Interface   → PascalCase
Enum        → PascalCase
Function    → camelCase
Variable    → camelCase
Constant    → UPPER_SNAKE_CASE
Package     → lowercase
```

예:

```text
PoseFrame
ExerciseAnalyzer
FrameAnalysisResult
ExerciseSessionSummary
PoseTrackingStatus
SquatAnalyzer
SquatPhase
```

---

# 4. Boolean Naming

Boolean은 의미가 분명한 Prefix를 사용한다.

권장:

```text
isReady
isTracking
isHolding
isAnalyzing
hasCameraPermission
hasValidPose
canAnalyze
```

지양:

```text
ready
tracking
valid
permission
```

---

# 5. File Naming

Kotlin 파일 이름은 주요 Class / Interface / Enum과 동일한
PascalCase를 사용한다.

예:

```text
PoseFrame.kt
PoseFrameMapper.kt
ExerciseAnalyzer.kt
FrameAnalysisResult.kt
SquatAnalyzer.kt
ExerciseViewModel.kt
```

---

# 6. 주요 Suffix 규칙

화면:

```text
~Screen
```

예:

```text
ExerciseScreen
ResultScreen
RecordScreen
```

ViewModel:

```text
~ViewModel
```

상태:

```text
~UiState
```

사용자 Event가 필요한 경우:

```text
~UiEvent
```

운동 분석:

```text
~Analyzer
~Phase
~Thresholds
```

예:

```text
SquatAnalyzer
SquatPhase
SquatThresholds
```

Network:

```text
~Request
~Response
~Dto
```

Database:

```text
~Entity
```

Data Access:

```text
~Repository
```

변환:

```text
~Mapper
```

---

# 7. 현재 구현과 목표 구조

Architecture 문서에 존재하는 Class 이름이
현재 Repository에 이미 구현되어 있다고 가정하지 않는다.

예:

```text
PoseFrame
FrameAnalysisResult
ExerciseSessionSummary
ExerciseViewModel
```

은 공통 기반 구현 단계에서 추가될 수 있다.

현재 코드를 먼저 확인하고 필요한 Class만 생성한다.

빈 Package, 빈 Interface, 사용하지 않는 Wrapper를
미리 만들어 두지 않는다.

---

# 8. Pose 관련 코드 규칙

운동 Analyzer는 MediaPipe 타입을 직접 사용하지 않는다.

지양:

```kotlin
fun analyze(
    result: PoseLandmarkerResult
)
```

지양:

```kotlin
val hip = landmarks[23]
```

권장:

```kotlin
fun analyze(
    frame: PoseFrame
): FrameAnalysisResult
```

그리고:

```kotlin
val hip =
    frame.points[PoseLandmark.LEFT_HIP]
```

MediaPipe Index와 S-care PoseLandmark Mapping은
Pose Layer에서 관리한다.

---

# 9. Pose 좌표 사용 규칙

운동 분석에서는 `docs/architecture.md`에 정의된
Canonical Pose Coordinate를 사용한다.

운동 Analyzer에서 다음을 직접 처리하지 않는다.

```text
Preview Pixel Coordinate

FILL_CENTER Crop Offset

Preview Scale

화면 Mirroring
```

이 항목은 Camera / Overlay 계층의 책임이다.

운동 Analyzer는 정규화 Pose Coordinate를 기준으로 계산한다.

---

# 10. Timestamp 규칙

`PoseFrame.timestampMs`는 분석용 Monotonic Timestamp이다.

예:

```text
SystemClock.uptimeMillis()
```

용도:

```text
Phase Transition

Rep Debounce

Movement Timing

Plank Hold Duration
```

다음 실제 DateTime과 혼동하지 않는다.

```text
startedAt
endedAt
createdAt
```

실제 DateTime은 Session / API 기록에서 사용한다.

---

# 11. ExerciseAnalyzer 규칙

모든 운동 Analyzer는 공통 `ExerciseAnalyzer`를 구현한다.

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

운동별 구현:

```text
SquatAnalyzer
LungeAnalyzer
PushUpAnalyzer
PlankAnalyzer
```

Analyzer는 한 운동 Session 동안 상태를 유지할 수 있다.

예:

```text
currentPhase
previousPhase
repetitionCount
holdDuration
lastTransitionTimestamp
```

State를 global 또는 static으로 공유하지 않는다.

---

# 12. Analyzer Thread 규칙

하나의 Analyzer Instance는 하나의 분석 실행 흐름에서 순차적으로 사용한다.

같은 Analyzer의:

```kotlin
analyze()
```

를 여러 Thread에서 동시에 호출하는 것을 전제로 설계하지 않는다.

Analyzer 자체에 불필요한 Lock이나 Thread-safe 구조를 추가하지 않는다.

UI State 업데이트는 Android Main Thread 규칙을 따른다.

---

# 13. 운동별 Phase

운동 Phase는 운동별 Enum으로 분리한다.

예:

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

다음처럼 모든 운동을 하나의 Enum에 넣지 않는다.

```text
MovementState
```

운동별 Phase의 최종 값은 해당 운동 구현 및 테스트 과정에서 확정한다.

---

# 14. FrameAnalysisResult 규칙

`FrameAnalysisResult`는 한 Frame에 대한 실시간 분석 결과이다.

사용 목적:

```text
실시간 UI 업데이트

현재 Phase

현재 Rep Count

현재 Hold Duration

현재 Feedback

Pose Tracking 상태
```

최종 Session Score나 실제 시작/종료 시간은 넣지 않는다.

반복 운동:

```text
repetitionCount 사용
holdDurationMs = null
```

Plank:

```text
repetitionCount = null
holdDurationMs 사용
```

의 방향을 따른다.

---

# 15. ExerciseSessionSummary 규칙

`ExerciseSessionSummary`는 운동 종료 후 최종 결과이다.

포함 대상:

```text
ExerciseType

StartedAt

EndedAt

DurationMs

Final Repetition Count 또는 Hold Duration

Final Score

Summary Feedback Codes
```

Session Summary와 Frame Result를 동일한 Model로 사용하지 않는다.

Backend API로 전송할 때도
Session Summary에서 필요한 값만 Request DTO로 변환한다.

---

# 16. PoseTrackingStatus / SessionStatus

Pose 입력 품질:

```text
PoseTrackingStatus
```

예:

```text
NO_POSE
LOW_CONFIDENCE
TRACKING
```

운동 Session Lifecycle:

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

Frame Tracking 상태와 Session 상태를 하나의 Enum에 섞지 않는다.

---

# 17. Threshold 규칙

운동 판정 기준값은 각 운동별 Threshold 파일에서 관리한다.

예:

```text
SquatThresholds.kt
LungeThresholds.kt
PushUpThresholds.kt
PlankThresholds.kt
```

지양:

```kotlin
if (kneeAngle < 90f) {
    ...
}
```

권장:

```kotlin
if (
    kneeAngle <
    SquatThresholds.BOTTOM_KNEE_ANGLE
) {
    ...
}
```

Threshold 값은 테스트 과정에서 변경 가능한 Tuning Parameter로 취급한다.

초기값을 최종 의학적 또는 절대적 기준처럼 표현하지 않는다.

---

# 18. AngleCalculator 규칙

여러 운동에서 재사용되는 수학 계산은 공통 Class에 둔다.

예:

```text
AngleCalculator
```

허용:

```text
3점 각도 계산

좌표 간 거리

필요한 기하 계산
```

지양:

```text
isGoodSquat()

isBadPlank()

isPushUpComplete()
```

운동 의미 판단은 각 운동 Analyzer에서 수행한다.

---

# 19. Feedback 규칙

Domain에서 자세 Feedback의 기준은 `FeedbackCode`이다.

예:

```text
KNEE_INWARD
HIP_TOO_LOW
HIP_TOO_HIGH
BODY_ALIGNMENT_ERROR
```

필요하면 다음 Metadata를 추가할 수 있다.

```text
FeedbackSeverity
BodyPart
```

Analyzer에서 최종 사용자 문장을 직접 작성하지 않는다.

지양:

```kotlin
"무릎이 안쪽으로 모였습니다."
```

권장 흐름:

```text
FeedbackCode
    ↓
UI Mapping
    ↓
strings.xml
    ↓
사용자 문구
```

`messageKey`를 Domain의 필수 Source로 사용하지 않는다.

---

# 20. FeedbackCode 추가 규칙

새 운동 구현 중 필요한 FeedbackCode가 없으면
기존 Code로 의미를 억지로 재사용하지 않는다.

새 Code가 공통 Contract에 필요하면
공통 변경 절차를 통해 추가한다.

이름은 자세 오류 의미를 명확하게 표현한다.

권장:

```text
KNEE_INWARD
HIP_TOO_LOW
```

지양:

```text
BAD_POSTURE_1
ERROR_A
```

---

# 21. Score 규칙

Score는 Session 단위 결과로 취급한다.

`FrameAnalysisResult`에 최종 Score를 넣지 않는다.

현재 Score 공식과 최종 범위는 TBD이다.

각 운동 담당자가 독립적으로 다음을 결정하지 않는다.

```text
Squat 100점 만점

Plank 5점 만점

오류마다 -10점
```

Score 정책이 확정되기 전에는 nullable 구조를 사용할 수 있다.

---

# 22. Missing Landmark 처리

필수 Landmark가 없다고 해서 임의의 좌표를 만들어 계산하지 않는다.

지양:

```text
Missing Point
→ (0, 0)
→ Angle 계산
```

권장:

```text
Required Landmark Missing
→ Tracking 품질 판단
→ 해당 Frame 분석 중단
```

`NO_POSE`와 `LOW_CONFIDENCE`의 구분은
공통 Pose 품질 정책을 따른다.

---

# 23. Visibility / Presence

Visibility / Presence 기준값은 공통 정책으로 관리한다.

각 운동 Analyzer가 다음처럼 서로 다른 값을 임의로 만들지 않는다.

```text
Squat = 0.5

Lunge = 0.7

Push-up = 0.4
```

특정 운동에서 별도 기준이 정말 필요하다면
그 이유를 먼저 검토한다.

---

# 24. Camera Perspective 고려

운동 분석은 Camera 위치의 영향을 받을 수 있다.

특히 2D Landmark 기반 계산에서는:

```text
정면

측면

비스듬한 각도
```

에 따라 동일한 실제 자세도 다른 값으로 나타날 수 있다.

따라서:

```text
2D Angle = 실제 3D 관절각
```

으로 가정하지 않는다.

Camera 시점에 민감한 판정은 Test와 촬영 조건을 함께 검토한다.

---

# 25. Compose Screen 규칙

Compose Screen은 UI 표현과 사용자 Interaction에 집중한다.

권장:

```kotlin
@Composable
fun ExerciseScreen(
    uiState: ExerciseUiState,
    onEvent: (ExerciseUiEvent) -> Unit
)
```

Composable 내부에서 다음을 직접 수행하지 않는다.

```text
운동 판정

관절 각도 계산

Repository 직접 호출

Database 접근

Network API 직접 호출
```

Camera Preview처럼 Android Platform View를 다루는 Component는 예외가 될 수 있다.

---

# 26. ViewModel 규칙

ViewModel의 주요 책임:

```text
UI State 관리

Exercise Session Lifecycle

Analyzer Result 수신

사용자 Event 처리

Repository 호출
```

ViewModel에서 MediaPipe의:

```text
PoseLandmarkerResult
NormalizedLandmark
```

를 직접 처리하지 않는다.

---

# 27. UI State 규칙

Screen은 가능한 한 명확한 `UiState`를 통해 렌더링한다.

예:

```kotlin
data class ExerciseUiState(
    val exerciseType: ExerciseType,
    val trackingStatus: PoseTrackingStatus,
    val repetitionCount: Int?,
    val holdDurationMs: Long?,
    val feedback: List<FeedbackCode>
)
```

실제 Field는 UI 구현 시 필요한 값만 추가한다.

UiState에 사용하지 않는 Domain 정보를 무조건 복사하지 않는다.

---

# 28. UiEvent 규칙

복잡한 사용자 Interaction이 있을 경우:

```text
~UiEvent
```

를 사용할 수 있다.

하지만 단순한 화면에도 의무적으로 Event Architecture를 만들지 않는다.

필요할 때 도입한다.

---

# 29. Repository 규칙

Repository Interface 이름:

```text
~Repository
```

예:

```text
ExerciseRepository
AuthRepository
UserRepository
```

UI가 Network 또는 Database 구현에 직접 의존하지 않도록 한다.

단, 아직 Data 기능이 없는 시점에
사용하지 않는 Repository를 미리 만들지 않는다.

---

# 30. Request / Response / DTO / Entity

API Request:

```text
~Request
```

API Response:

```text
~Response
```

Android Network Model이 별도로 필요한 경우:

```text
~Dto
```

JPA Persistence Model:

```text
~Entity
```

예:

```text
ExerciseRecordCreateRequest

ExerciseRecordResponse

ExerciseRecordDto

ExerciseRecordEntity
```

API DTO와 JPA Entity를 같은 Class로 사용하지 않는다.

---

# 31. Mapper 규칙

서로 다른 Layer의 데이터 형식 변환은 Mapper를 사용할 수 있다.

예:

```text
PoseFrameMapper

ExerciseRecordMapper
```

Mapper의 책임:

```text
Model A → Model B 변환
```

Mapper 안에 Business Logic을 넣지 않는다.

단순 변환이 한 줄 수준인데도 무조건 별도 Mapper Class를 만드는 등
과도한 추상화는 하지 않는다.

---

# 32. Null 처리

불필요한 `!!` 사용을 피한다.

지양:

```kotlin
poseFrame!!
```

권장:

```kotlin
val frame = poseFrame ?: return
```

Nullable은 실제 Domain 의미가 있는 경우에 사용한다.

예:

```text
Plank의 repetitionCount = null

Squat의 holdDurationMs = null

아직 계산되지 않은 score = null
```

`0`과 `null`의 의미를 혼용하지 않는다.

---

# 33. Function Responsibility

하나의 함수가 지나치게 많은 책임을 가지지 않도록 한다.

예를 들어 `SquatAnalyzer.analyze()`가 너무 커진다면:

```text
validateRequiredPoints()

calculateMetrics()

detectPhase()

updateRepetitionCount()

generateFeedback()
```

등으로 적절히 분리할 수 있다.

그러나 한 줄짜리 함수 수십 개를 만드는 과도한 분리도 피한다.

---

# 34. Error Handling

예외를 무시하지 않는다.

지양:

```kotlin
try {
    ...
} catch (e: Exception) {
}
```

개발 단계에서는 최소한 오류 원인을 확인할 수 있어야 한다.

예:

```kotlin
Log.e(
    "PoseLandmarker",
    "Pose analysis failed",
    e
)
```

사용자 표시 오류와 개발용 Log는 구분한다.

---

# 35. Logging

Log Tag는 Class 또는 기능 이름을 사용한다.

예:

```text
FrameAnalyzer
PoseLandmarkerHelper
SquatAnalyzer
ExerciseRepository
```

매 Frame마다 과도한 Log를 출력하지 않는다.

다음을 Log에 출력하지 않는다.

```text
Password

JWT Token

Authorization Header

Database Credential

민감한 사용자 정보
```

---

# 36. Comment

코드로 의미가 충분한 경우 불필요한 주석을 작성하지 않는다.

좋은 주석은 다음을 설명한다.

```text
왜 특정 Camera 보정이 필요한가?

왜 이 Threshold가 임시값인가?

왜 특정 State Transition을 막는가?

Android API의 어떤 제약 때문에 필요한가?
```

"무엇을 하는 코드인지"보다 "왜 이렇게 했는지"를 설명한다.

---

# 37. TODO

의미 없는 TODO는 작성하지 않는다.

지양:

```kotlin
// TODO
```

권장:

```kotlin
// TODO: 실제 Squat 촬영 테스트 후 bottom knee-angle threshold 조정
```

중요한 TBD 항목은 `decision-log.md`와 함께 관리한다.

---

# 38. Dependency

새 Dependency 추가는 `AGENTS.md`의 변경 규칙을 따른다.

추가 전에 최소한 확인한다.

```text
기존 Library로 해결 가능한가?

Kotlin / Android SDK만으로 가능한가?

정말 프로젝트에 필요한가?

minSdk와 호환되는가?

유지보수되고 있는가?
```

AI가 익숙하다는 이유만으로 Library를 추가하지 않는다.

---

# 39. Unit Test Naming

테스트 Class:

```text
대상 Class + Test
```

예:

```text
AngleCalculatorTest
PoseFrameMapperTest
SquatAnalyzerTest
PlankAnalyzerTest
```

테스트 함수는 한 가지 스타일을 팀 전체에서 유지한다.

예:

```kotlin
@Test
fun calculateAngle_returns90Degrees_whenPointsFormRightAngle() {
    ...
}
```

또는:

```kotlin
@Test
fun `calculateAngle returns 90 degrees for right angle`() {
    ...
}
```

최종 스타일은 팀에서 하나를 선택한다.

---

# 40. Analyzer Test 규칙

Analyzer Test에서는 CameraX와 MediaPipe를 실행하지 않는다.

기본:

```text
PoseFrame Fixture
      ↓
ExerciseAnalyzer
      ↓
FrameAnalysisResult
      ↓
Assertion
```

주요 Test:

```text
Phase Transition

Repetition Counting

Hold Duration

Missing Landmark

Low Confidence

Threshold Boundary

Feedback Generation

reset()
```

---

# 41. Frame Sequence Test

반복 횟수와 운동 상태 전환은
단일 Frame 하나보다 Frame Sequence로 검증한다.

예:

```text
READY
→ DESCENDING
→ BOTTOM
→ ASCENDING
→ READY
→ 1 Rep
```

Plank:

```text
READY
→ HOLDING
→ Timestamp 증가
→ Hold Duration 증가
```

---

# 42. Timestamp 기반 Test

시간 기반 Test는 실제 Clock에 직접 의존하지 않는다.

Fixture Timestamp를 명시한다.

예:

```text
1000 ms
2000 ms
3000 ms
```

이를 통해 Test가 매번 같은 결과를 내도록 한다.

---

# 43. Threshold Boundary Test

Threshold 조건은 최소한 다음을 확인한다.

```text
Threshold 바로 아래

Threshold와 동일

Threshold 바로 위
```

`<`, `<=`, `>`, `>=` 오류를 방지한다.

---

# 44. Test Fixture

공통 Fixture는 `docs/architecture.md`의 Canonical Coordinate를 사용한다.

예:

```text
squatReadyFrame

squatBottomFrame

normalSquatOneRepFrames

pushUpBottomFrame

validPlankFrames
```

실제 사용자 영상이나 개인 식별 정보를 Test Resource로 저장하지 않는다.

---

# 45. Formatting / Import

IDE Formatting을 사용할 수 있다.

단, 기능 PR에서 관련 없는 파일 전체를 Formatting하지 않는다.

사용하지 않는 Import는 제거한다.

불필요한 Wildcard Import는 피한다.

---

# 46. 과도한 구조 도입 금지

현재 S-care는 4인 / 약 3개월 규모 프로젝트이다.

필요하지 않은 다음 구조를 미리 도입하지 않는다.

```text
Android Multi-module

Microservice

복잡한 Generic Base Layer

불필요한 Factory

과도한 Interface 계층

사용하지 않는 Repository

사용하지 않는 Mapper

복잡한 Event System
```

실제 문제가 발생할 때 추가한다.

---

# 47. 기능 완료 기준

작업 완료 전에 확인한다.

```text
요구 기능이 구현되었는가?

현재 Architecture Contract를 지켰는가?

Naming Convention을 지켰는가?

담당하지 않는 파일을 불필요하게 수정하지 않았는가?

MediaPipe 타입이 Analysis로 노출되지 않았는가?

Threshold가 Magic Number로 흩어지지 않았는가?

Frame과 Session 결과를 혼합하지 않았는가?

0과 null 의미를 혼용하지 않았는가?

관련 Test가 있는가?

Build 또는 Test 결과를 확인했는가?
```

---

# 48. 핵심 요약

```text
Pose 입력은 PoseFrame으로 통일한다.

MediaPipe 타입은 Pose Layer 밖으로 최소화한다.

운동 Analyzer는 ExerciseAnalyzer를 구현한다.

FrameAnalysisResult는 실시간 결과이다.

ExerciseSessionSummary는 최종 운동 결과이다.

PoseTrackingStatus와 ExerciseSessionStatus를 분리한다.

운동별 Phase를 사용한다.

FeedbackCode를 Domain 기준으로 사용한다.

최종 사용자 문구는 UI Resource에서 관리한다.

Score는 Session 단위이다.

Plank repetitionCount는 null이다.

반복 운동 holdDurationMs는 null이다.

Threshold는 운동별 파일에서 관리한다.

공통 Math와 운동 판정을 분리한다.

Canonical Pose Coordinate를 사용한다.

Camera 없이 Analyzer Unit Test가 가능해야 한다.

필요한 구조만 구현한다.

과도한 Architecture를 만들지 않는다.
```

---

# 49. 자세 분석 Threshold 및 Feedback 보충 원칙

## Threshold 결정 원칙

운동별 Threshold 관리와 Feedback의 기본 원칙은 각각 #17, #19를 따른다.
Threshold는 단순한 미완성 항목이 아니라 실측과 테스트를 통해 결정하는 설계 변수이다.

다음 절차를 사용한다.

```text
초기 기준 설정
        ↓
MediaPipe Pose 실제 테스트
        ↓
Landmark 및 Feature 로그 확인
        ↓
정상 자세와 오류 자세 비교
        ↓
Threshold 조정
        ↓
반복 테스트
        ↓
최종 기준 확정
```

## Feedback 원칙

자세 분석 내부에서는 Error Type / FeedbackCode를 중심으로 처리한다.
사용자 표시 문자열 원칙은 #19를 따른다.

한 Frame에서 복수 오류가 발생할 가능성을 고려한다.
현재 LiveExerciseDisplay는 severity로 정렬한 실제 피드백을 보존하고, Live UI의 대표 문구와 TTS는 동일한 첫 피드백을 사용한다. 이는 현재 구현 관측이며 새로운 전역 오류 우선순위 계약을 뜻하지 않는다. 후속 표시 정책 변경은 기존 코드·테스트와 함께 검토한다.
