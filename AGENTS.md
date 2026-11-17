# S-care AI Agent Development Rules

이 문서는 S-care 프로젝트에서 팀원과 AI Agent가 작업할 때 따라야 하는
최상위 공통 행동 규칙을 정의한다.

세부 Architecture, Coding Convention, Git Workflow, API Contract는
각 전용 문서를 따른다.

---

## 1. 프로젝트 기본 정보

S-care는 Android 기반 홈트레이닝 자세 분석 및 코칭 애플리케이션이다.

지원 운동:

```text
SQUAT
LUNGE
PUSH_UP
PLANK
```

기본 기술:

```text
Android
- Kotlin
- Jetpack Compose
- CameraX
- MediaPipe Pose Landmarker

Backend
- Spring Boot
- Java
- Spring Security
- JWT
- JPA
- 현재 기본 DB: PostgreSQL 17 (사용자 요청에 따른 통합본)
- 마이그레이션: Flyway V1/V2, 일반 회귀 테스트: H2
- AWS: 후속 배포 검토
```

자세 분석은 Android 기기 내부에서 수행한다.

운동 영상은 저장하지 않는다.

Camera Frame, Raw Pose Result, PoseFrame Sequence를 서버로 지속적으로 전송하지 않는다.

현재 개별 운동은 종료 후 필요한 Session 요약을 전달한다. 확정된 루틴 정책의 세트/운동 체크포인트 저장은 향후 요약 데이터 계약으로 별도 구현하며, 영상·프레임·Raw Pose 전송 금지 원칙은 유지한다.

---

## 2. 작업 시작 전 필수 확인

AI Agent는 작업 전에 반드시 다음을 확인한다.

```text
1. 현재 Git Branch
2. git status
3. AGENTS.md
4. 작업과 관련된 docs 문서
5. 관련 기존 코드
6. 관련 Test
```

기본 명령:

```bash
git branch --show-current
git status
```

작업 내용에 따라 다음 문서를 확인한다.

```text
docs/architecture.md
docs/development-guidelines.md
docs/git-workflow.md
docs/api-contract.md
docs/decision-log.md
```

Android 역할별 작업은 [Android 담당별 안내](docs/development-guidelines.md#android-담당별-안내)를 확인한다. 다른 담당 영역의 문서는 [개발 문서 목차](docs/README.md)에서 확인할 수 있다.

---

## 3. Source of Truth

Source of Truth는 목적에 따라 구분한다.

### 설계 / 계약 / 팀 규칙

다음 문서를 기준으로 한다.

```text
AGENTS.md
docs/architecture.md
docs/development-guidelines.md
docs/git-workflow.md
docs/api-contract.md
docs/decision-log.md
```

### 현재 구현 상태 / 실제 동작

다음을 기준으로 한다.

```text
현재 Source Code
Build 결과
Test 결과
실제 Emulator / Device 동작
```

문서에 목표 구조가 적혀 있다고 해서
해당 Class나 기능이 현재 이미 구현되어 있다고 가정하지 않는다.

문서와 코드가 다른 경우:

```text
문서가 오래된 것인지
코드가 계약을 위반한 것인지
```

먼저 확인한다.

AI Agent가 임의로 코드 또는 문서 한쪽을 다른 쪽에 맞추지 않는다.

---

## 4. 현재 구현과 목표 구조 구분

현재는 네 운동 분석·세션·Compose 화면 및 Auth/User/운동 기록 API 연결 코드가 존재하는 단계다.
PoseFrame/Mapper, ExerciseAnalyzer/FrameAnalysisResult/ExerciseSessionSummary,
운동별 ViewModel/UiState와 Repository도 구현되어 있다. 이름만 보고 빈 계층을 추가하지 않는다.

- [현재 구현 현황](docs/current-implementation-status.md): 기준 커밋·코드·실행 증거
- [루틴 요구사항](docs/routine-requirements.md): R01~R35 DECIDED, 현재 PLANNED
- [개발 로드맵](docs/development-roadmap.md): Android·Backend·DB의 선행 관계

IMPLEMENTED와 VERIFIED, 제품 DECIDED와 API FIXED는 서로 다른 상태다.
코드와 문서의 오래된 구현 설명이 다르면 실제 코드로 정정하되, 승인된 계약/보안/ADR/요구사항과의 충돌은 보고한다.
과거 보고서는 해당 시점의 이력이며 최신 구현을 대신하지 않는다.

---

## 5. 핵심 Android Architecture 방향

목표 분석 흐름은 다음과 같다.

```text
CameraX / MediaPipe
        ↓
PoseFrameMapper
        ↓
PoseFrame
        ↓
ExerciseAnalyzer
        ↓
FrameAnalysisResult
        ↓
ExerciseViewModel / UiState
        ↓
Compose UI
```

운동 종료 후:

```text
ExerciseSessionSummary
        ↓
ExerciseRecordCreateRequest
        ↓
Backend API
```

실시간 Frame 분석 결과와
운동 Session 최종 결과를 하나의 Model로 혼합하지 않는다.

---

## 6. Pose Domain 원칙

MediaPipe 타입은 가능한 한 `pose` 영역에 제한한다.

예:

```text
PoseLandmarkerResult
NormalizedLandmark
MPImage
```

운동 Analyzer는 MediaPipe 타입에 직접 의존하지 않는다.

운동 분석의 공통 입력은 `PoseFrame`을 사용한다.

단, `PoseFrame`의 정확한 좌표계, rotation, mirroring, crop,
visibility / presence 정책은 `docs/architecture.md`에서 확정된 규칙을 따른다.

확정되지 않은 좌표 규칙을 AI Agent가 임의로 결정하지 않는다.

---

## 7. 분석 결과 구조

실시간 분석 결과와 Session 최종 결과를 구분한다.

### FrameAnalysisResult

한 Frame 분석 결과를 표현한다.

주요 책임 예:

```text
Pose Tracking 상태
운동별 Phase
현재 Rep / Hold 진행 상태
실시간 Feedback
Debug / Analysis Metric
```

### ExerciseSessionSummary

운동 Session 종료 후 최종 결과를 표현한다.

주요 책임 예:

```text
ExerciseType
StartedAt
EndedAt
Duration
Final Repetition Count
Final Hold Duration
Final Score
Summary Feedback Codes
```

Backend에는 `ExerciseSessionSummary`를 기준으로 필요한 값만 변환하여 전송한다.

---

## 8. 상태 모델 원칙

Frame 수준 상태와 Session 수준 상태를 하나의 Enum에 섞지 않는다.

예상 구분:

```text
PoseTrackingStatus

ExerciseSessionStatus
```

운동 동작 상태는 운동별 Phase를 사용한다.

```text
SquatPhase
LungePhase
PushUpPhase
PlankPhase
```

모든 운동 상태를 하나의 공통 MovementState에 넣지 않는다.

---

## 9. Feedback 원칙

운동 Analyzer는 최종 사용자 문장을 직접 생성하지 않는다.

Domain의 기준은 `FeedbackCode`로 통일한다.

예:

```text
KNEE_INWARD
HIP_TOO_LOW
HIP_TOO_HIGH
```

필요한 경우 다음 Metadata를 함께 가질 수 있다.

```text
Severity
BodyPart
```

실제 표시 문구는 Android UI / Resource 계층에서
`FeedbackCode`를 기반으로 결정한다.

Backend에 저장해야 할 경우에도
사용자 표시 문자열보다 `FeedbackCode`를 우선한다.

---

## 10. Threshold / 공통 계산 규칙

운동 판정 기준값을 Analyzer 내부에 Magic Number로 흩어놓지 않는다.

운동별 Threshold를 사용한다.

```text
SquatThresholds
LungeThresholds
PushUpThresholds
PlankThresholds
```

여러 운동에서 재사용되는 수학 계산은 공통 영역에 둔다.

예:

```text
AngleCalculator
```

공통 계산 Class는 수학적 계산만 담당한다.

운동 의미 판단은 각 운동 Analyzer가 담당한다.

Threshold의 최종값은 실제 테스트 전까지 확정값으로 간주하지 않는다.

---

## 11. Package Ownership

기본 Ownership은 다음과 같다.

### Android Core / Integration

```text
camera/**
pose/**
analysis/common/**
Android 공통 구조
Navigation
Android Build 설정
```

### Lower Body

```text
analysis/squat/**
analysis/lunge/**
관련 운동 UI
관련 Test
```

### Upper Body / UI

```text
analysis/pushup/**
analysis/plank/**
관련 운동 UI
Result / Record UI
관련 Test
```

### Backend

```text
backend/**
Authentication
Security
User
Exercise Record
Database 연동 (DB 담당자와 협업)
Backend Test
```

### DB 담당

DBMS 비교·선정 제안, Entity/ERD, 루틴/세트/실행 스냅샷, 무결성·인덱스,
영속 저장·마이그레이션 및 서버 재시작 보존 검증을 담당한다. DBMS는 팀 최종 선정 전 TBD다.
Backend는 루틴 API·실행 권한·부분 실적·동기화 서버 규칙을, Android는 기존 세션 연결·UI·기기 동기화를 담당한다.

### 공동 관리

```text
docs/api-contract.md
```

Android Core 담당자와 Backend 담당자가 공동 검토한다.

Ownership은 수정 금지가 아니라
변경 책임과 Review 기준을 의미한다.

---

## 12. 변경 전 확인이 필요한 작업

다음과 같은 고위험 변경은
작업 전에 사용자 또는 담당자에게 변경안을 설명한다.

```text
공통 Contract 변경

PoseFrame 구조 변경

FrameAnalysisResult 구조 변경

ExerciseSessionSummary 구조 변경

API Contract Breaking Change

Gradle / Version Catalog 변경

새 Dependency 추가

AndroidManifest Permission / Component 변경

Security 구조 변경

DB Schema의 큰 변경

Package 대규모 이동

공통 파일 대규모 Refactoring
```

반대로 담당 영역 내부의 다음 작업은
문서와 기존 Contract를 지키는 범위에서 별도 승인 없이 진행할 수 있다.

```text
일반적인 기능 구현

Private Function 추가

담당 운동 Analyzer 구현

Unit Test 추가

기존 Bug 수정

작은 코드 정리
```

모든 사소한 수정마다 승인을 요구하지 않는다.

---

## 13. Git 규칙

`main`에서 직접 기능 개발하지 않는다.

기본 흐름:

```text
latest main
    ↓
feature / fix / docs branch
    ↓
development
    ↓
test
    ↓
commit
    ↓
push
    ↓
Pull Request
    ↓
review
    ↓
merge
```

모든 새 Branch는 가능한 한 최신 `main`에서 생성한다.

공통 Contract 변경은 기능 구현 PR과 분리하는 것을 우선한다.

사용자의 명시적인 요청 없이 다음 작업을 하지 않는다.

```text
git reset --hard
git push --force
branch 강제 삭제
사용자의 변경사항 삭제
```

세부 규칙은 `docs/git-workflow.md`를 따른다.

---

## 14. AI Agent 작업 범위

AI Agent는 요청받은 목적에 필요한 범위만 수정한다.

요청과 관계없이 다음을 함께 수행하지 않는다.

```text
대규모 Refactoring
Package 전체 이동
Class 대량 Rename
관계없는 Formatting
새 Architecture 도입
새 Dependency 추가
다른 담당자 영역 대규모 수정
```

개선할 부분을 발견했지만 현재 작업과 직접 관계없다면
수정하지 않고 별도 제안으로 남긴다.

---

## 15. TBD 항목 처리

`docs/decision-log.md`,
`docs/api-contract.md`,
`docs/architecture.md`
등에서 TBD로 표시된 항목은 AI Agent가 임의로 확정하지 않는다.

대표 예:

```text
최종 자세 Score 공식

최종 Threshold 값

Front Camera 사용 시 mirroring 및 좌우 해석 정책

Visibility / Presence 기준

Refresh Token

Logout 정책

Password 정책

Goal API

DB Migration Tool

AWS 세부 Architecture
```

구현에 결정이 꼭 필요하면
선택지와 영향을 설명하고 팀 결정 후 진행한다.

---

## 16. Test 원칙

운동 Analyzer는 CameraX / MediaPipe 없이 테스트할 수 있어야 한다.

기본 방향:

```text
PoseFrame Fixture
      ↓
ExerciseAnalyzer
      ↓
FrameAnalysisResult
      ↓
Assertion
```

운동 Session 결과도 필요한 경우 별도로 검증한다.

```text
Frame Sequence
      ↓
Analyzer / Session
      ↓
ExerciseSessionSummary
      ↓
Assertion
```

CameraX / MediaPipe 자체는 Emulator 또는 실제 Device에서 Smoke Test한다.

실행하지 않은 Test를 실행했다고 보고하지 않는다.

---

## 17. Backend Boundary

Backend는 실시간 Pose 분석을 담당하지 않는다.

Android에서 처리:

```text
Pose Analysis
Exercise Phase
Rep Count
Hold Duration
Realtime Feedback
```

Backend에서 처리:

```text
Authentication
User
Exercise Record
Goal
Persistent Storage
```

Backend에는 운동 종료 후 필요한 Session Summary만 전달한다.

---

## 18. 작업 완료 보고

AI Agent는 작업 완료 후 최소한 다음을 보고한다.

```text
## 변경 파일

- ...

## 구현 내용

- ...

## 검증

- Build
- Test
- Emulator / Device 확인 여부

## 공통 Contract 변경

- 없음
또는
- 변경 내용

## 다른 담당자 영향

- 없음
또는
- 필요한 대응

## 남은 문제

- ...

## 다음 단계

- ...
```

---

## 19. 핵심 원칙 요약

S-care 개발에서 가장 중요한 규칙은 다음과 같다.

```text
1. 현재 구현과 목표 Architecture를 구분한다.

2. MediaPipe 타입을 운동 Analyzer에 직접 노출하지 않는다.

3. 운동 분석 입력은 PoseFrame으로 통일한다.

4. 실시간 Frame 결과와 Session 최종 결과를 분리한다.

5. Frame 상태와 Session 상태를 분리한다.

6. 운동별 Phase를 독립적으로 관리한다.

7. FeedbackCode를 Domain의 기준으로 사용한다.

8. Threshold와 공통 Math를 운동 판정 로직과 분리한다.

9. 영상과 Raw Pose Sequence를 서버에 저장하지 않는다.

10. 공통 Contract 변경은 별도로 검토한다.

11. 담당 영역 내부의 일반 구현까지 과도하게 승인받지 않는다.

12. 문서는 설계와 계약의 기준이고,
    실제 구현 상태는 코드와 Test가 기준이다.

13. AI Agent마다 다른 Architecture를 만들지 않는다.

14. 팀원들이 마지막에 통합 가능한 구조를 유지한다.
```
