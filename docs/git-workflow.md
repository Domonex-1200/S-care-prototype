# S-care Git Workflow

이 문서는 S-care 팀의 Git / GitHub 협업 규칙을 정의한다.

목표는 복잡한 Git 전략을 사용하는 것이 아니라
4명의 팀원이 동시에 개발하면서도 `main`을 안정적으로 유지하고,
충돌과 작업 손실을 줄이는 것이다.

---

# 1. 기본 원칙

다음 원칙을 따른다.

```text
main에서 직접 기능 개발하지 않는다.

모든 기능은 별도 Branch에서 작업한다.

하나의 Branch는 하나의 주요 목적을 가진다.

작업 완료 후 Pull Request를 통해 main에 반영한다.

공통 Contract 변경은 일반 기능 구현과 가능한 한 분리한다.

다른 팀원의 작업을 임의로 삭제하거나 덮어쓰지 않는다.
```

---

# 2. main Branch

`main`은 항상 다음 상태를 목표로 한다.

```text
Build 가능한 상태

팀원이 새 Branch를 시작할 수 있는 상태

검토되지 않은 대규모 변경이 없는 상태
```

일반적인 기능 개발은 `main`에서 직접 하지 않는다.

긴급한 단순 문서 수정이라도
가능하면 별도 Branch + PR을 사용한다.

---

# 3. 새 작업 시작 방법

새 기능을 시작하기 전에 최신 `main`을 기준으로 Branch를 생성한다.

기본 예:

```bash
git switch main
git pull origin main
git switch -c feature/squat-analysis
```

Branch 생성 후 확인:

```bash
git branch --show-current
git status
```

현재 작업 중인 변경사항이 남아 있다면
무작정 Branch를 바꾸지 말고 먼저 상태를 확인한다.

---

# 4. Branch Naming

기본 형식:

```text
feature/<name>
fix/<name>
docs/<name>
refactor/<name>
test/<name>
```

예:

```text
feature/squat-analysis

feature/lunge-analysis

feature/auth-api

feature/exercise-record-api

feature/result-screen

fix/pose-overlay

docs/team-development-foundation

refactor/camera-preview

test/squat-analyzer
```

Branch 이름은 작업 목적을 짧고 명확하게 표현한다.

---

# 5. 역할별 Branch 예시

Android Core:

```text
feature/analysis-contract

feature/pose-frame

feature/pose-overlay-integration

feature/navigation
```

Lower Body:

```text
feature/squat-analysis

feature/lunge-analysis
```

Upper Body / UI:

```text
feature/pushup-analysis

feature/plank-analysis

feature/result-screen
```

Backend:

```text
feature/auth-api

feature/user-api

feature/exercise-record-api
```

AWS 관련 작업은 Backend 기본 기능이 안정된 이후 별도 Branch로 진행한다.

---

# 6. 하나의 Branch = 하나의 주요 목적

하나의 Branch에 관련 없는 작업을 함께 넣지 않는다.

권장:

```text
feature/squat-analysis

- SquatAnalyzer
- SquatPhase
- SquatThresholds
- Squat Test
```

지양:

```text
feature/squat-analysis

- SquatAnalyzer
- Camera refactor
- Login API
- README 수정
- Plank UI
```

관련 없는 작업을 발견하면 별도 Branch 또는 후속 작업으로 분리한다.

---

# 7. 공통 Contract 변경

다음과 같은 공통 Contract는
운동별 기능 Branch에서 임의로 변경하지 않는 것을 원칙으로 한다.

```text
PoseLandmark

PosePoint

PoseFrame

PoseFrameMapper

ExerciseAnalyzer

ExercisePhase

FrameAnalysisResult

PoseTrackingStatus

ExerciseSessionStatus

ExerciseSessionSummary

PostureFeedback

FeedbackCode

docs/api-contract.md
```

공통 변경이 필요한 경우:

```text
1. 필요한 이유 확인

2. 영향 범위 확인

3. 담당자와 변경 방향 합의

4. 가능하면 별도 Branch / PR에서 변경

5. main 반영

6. 각 Feature Branch가 최신 main 반영
```

---

# 8. 공통 Contract Branch 예시

예:

```text
feature/analysis-contract
```

포함 가능:

```text
PoseFrame

ExerciseAnalyzer

FrameAnalysisResult

ExerciseSessionSummary

공통 Fixture

관련 Unit Test
```

공통 Contract가 안정된 후
운동별 Branch가 이를 기준으로 개발한다.

---

# 9. Commit 전 확인

Commit 전에 반드시:

```bash
git status
```

를 확인한다.

확인:

```text
의도한 파일만 변경되었는가?

다른 팀원의 변경을 실수로 포함하지 않았는가?

Generated File이나 Local 설정이 포함되지 않았는가?

불필요한 파일이 추가되지 않았는가?
```

가능하면:

```bash
git diff
```

또는 Staged 상태에서는:

```bash
git diff --staged
```

로 변경 내용을 확인한다.

---

# 10. git add

가능하면 변경한 파일을 이해한 뒤 Stage한다.

예:

```bash
git add android/app/src/main/java/com/scare/app/analysis/squat/
```

또는 변경 범위를 모두 확인한 경우:

```bash
git add .
```

를 사용할 수 있다.

`git add .` 사용 전에는 반드시 `git status`를 확인한다.

---

# 11. Commit Message

기본 형식:

```text
<type>: <summary>
```

주요 Type:

```text
feat
fix
docs
refactor
test
chore
```

예:

```text
feat: implement squat analyzer

fix: correct pose overlay alignment

docs: add team development guidelines

refactor: separate pose frame mapping

test: add plank analyzer tests

chore: update Android dependencies
```

Commit Message는 변경 내용을 간결하게 표현한다.

---

# 12. Commit 단위

하나의 Commit에는 가능한 한
하나의 논리적인 변경을 담는다.

권장:

```text
feat: add PoseFrame domain model

test: add PoseFrameMapper tests
```

지양:

```text
update files

final

fix stuff

changes
```

너무 작은 수정마다 Commit을 만들 필요는 없지만
완전히 다른 목적의 변경을 하나의 Commit에 섞지 않는다.

---

# 13. Push

처음 Branch를 Push할 때:

```bash
git push -u origin <branch-name>
```

예:

```bash
git push -u origin feature/squat-analysis
```

이후:

```bash
git push
```

를 사용할 수 있다.

AI Agent는 사용자가 명시적으로 요청하지 않았다면
자동으로 commit 또는 push하지 않는다.

---

# 14. Pull Request

작업이 완료되면 GitHub에서 Pull Request를 생성한다.

기본:

```text
Base:
main

Compare:
현재 Feature Branch
```

PR 제목은 작업 목적을 명확하게 작성한다.

예:

```text
feat: implement squat analysis

feat: add authentication API

docs: add team development foundation
```

---

# 15. PR 설명

PR에는 최소한 다음 내용을 작성한다.

```text
## 변경 내용

- 무엇을 구현했는지

## 주요 파일

- 주요 변경 파일

## 검증

- Build
- Unit Test
- Emulator / API Test

## 영향 범위

- 다른 팀원 또는 공통 Contract 영향

## 남은 문제

- 없다면 "없음"
```

필요하면 Screenshot 또는 Log를 추가할 수 있다.

---

# 16. 하나의 PR = 하나의 주요 목적

PR 하나에는 하나의 주요 작업을 담는다.

예:

```text
Squat Analysis PR

Auth API PR

Result Screen PR
```

다음처럼 여러 기능을 하나의 PR에 넣지 않는다.

```text
Squat + Login + Camera Refactor + AWS
```

PR이 너무 커지면 Review와 Conflict 해결이 어려워진다.

---

# 17. Review

`main` Merge 전 최소 1명의 다른 팀원이
PR을 확인하는 것을 권장한다.

특히 다음 변경은 반드시 다른 팀원이 확인하는 것을 우선한다.

```text
공통 Contract

Pose Architecture

API Contract

Security

Database Schema

Gradle / Dependency

AndroidManifest

Navigation 공통 구조
```

단순한 담당 영역 내부 구현은
지나치게 복잡한 Review 절차를 만들지 않는다.

---

# 18. Review 확인 항목

Reviewer는 최소한 다음을 확인한다.

```text
요구 기능이 구현되었는가?

담당 범위를 벗어난 변경이 없는가?

공통 Contract를 임의로 변경하지 않았는가?

Build / Test 결과가 있는가?

다른 팀원의 작업과 충돌 가능성이 있는가?

불필요한 Dependency가 추가되지 않았는가?

민감 정보가 Commit되지 않았는가?
```

---

# 19. Merge 방식

팀에서는 가능하면 하나의 Merge 방식을 일관되게 사용한다.

초기 권장 방식:

```text
Squash and merge
```

장점:

```text
Feature Branch의 여러 작은 Commit을
main에서는 하나의 기능 단위 Commit으로 정리할 수 있다.
```

단, Merge 방식은 팀원이 GitHub 설정을 함께 확인한 후
하나로 통일한다.

---

# 20. Merge 후 Branch 정리

PR이 `main`에 Merge된 후:

```bash
git switch main
git pull origin main
```

로 최신 상태를 받는다.

완료된 Local Branch가 더 이상 필요 없다면
상태를 확인한 뒤 삭제할 수 있다.

예:

```bash
git branch -d feature/squat-analysis
```

강제 삭제:

```bash
git branch -D
```

는 일반적으로 사용하지 않는다.

---

# 21. 작업 중 main 변경사항 반영

다른 팀원의 PR이 먼저 Merge되어
현재 Feature Branch에 최신 main이 필요한 경우:

```bash
git fetch origin
git merge origin/main
```

을 기본 방법으로 사용할 수 있다.

Git 사용이 익숙하지 않은 팀에서는
복잡한 History Rewrite를 피하기 위해
rebase를 필수로 사용하지 않는다.

---

# 22. Conflict 발생 시

Merge Conflict가 발생하면 먼저:

```bash
git status
```

를 확인한다.

Conflict 파일을 하나씩 확인하고:

```text
내 변경

main 변경

두 변경을 함께 유지해야 하는지
```

판단한다.

특히 다음 파일의 Conflict는 자동으로 임의 해결하지 않는다.

```text
PoseFrame

ExerciseAnalyzer

FrameAnalysisResult

ExerciseSessionSummary

docs/api-contract.md

Gradle 파일

AndroidManifest.xml

Security 설정

DB Schema
```

공통 파일 Conflict는 관련 담당자와 확인한다.

---

# 23. AI Agent와 Conflict

AI Agent에게 Conflict 해결을 요청할 수 있지만
AI가 임의로 한쪽 변경을 삭제하게 두지 않는다.

Agent에게 최소한 다음을 확인하게 한다.

```text
Conflict 양쪽 변경 내용

각 변경의 목적

현재 Architecture Contract

관련 담당자 영역
```

공통 Contract Conflict는
사용자 확인 없이 자동 해결하지 않는다.

---

# 24. 금지하는 위험한 Git 작업

사용자 또는 팀원의 명확한 확인 없이 다음 작업을 하지 않는다.

```text
git reset --hard

git clean -fd

git push --force

git push --force-with-lease

공유 Branch 강제 삭제

다른 사람 Commit History 변경

사용자 작업 내용 삭제
```

문제가 발생했다고 해서
바로 Repository를 초기화하지 않는다.

---

# 25. 작업 중 다른 변경 발견

`git status`에서 내가 작업하지 않은 변경을 발견하면
임의로 삭제하지 않는다.

예:

```text
Modified file

Untracked file

다른 팀원 작업 흔적
```

먼저 변경의 출처를 확인한다.

AI Agent도 자신이 생성하지 않은 변경을
자동으로 restore 또는 delete하지 않는다.

---

# 26. Dependency / Manifest 변경

다음 변경은 다른 팀원에게 영향을 줄 수 있다.

```text
libs.versions.toml

build.gradle.kts

AndroidManifest.xml

Backend build 설정
```

가능하면 기능 PR 안에서 필요한 이유를 명확히 설명한다.

관련 없는 Dependency 정리를 함께 하지 않는다.

---

# 27. API Contract 변경

Android와 Backend 사이의 API 변경은
Backend 담당자만 독립적으로 결정하지 않는다.

기본 흐름:

```text
변경 필요 발견

↓

Android / Backend 영향 확인

↓

docs/api-contract.md 수정

↓

Review

↓

구현
```

Breaking Change는 다른 Feature Branch가 사용하는지 먼저 확인한다.

---

# 28. Database 변경

DB Schema 변경은 Backend PR에 명확하게 작성한다.

예:

```text
추가 Table

추가 Column

삭제 Column

Constraint 변경

Migration 필요 여부
```

다른 팀원의 Local DB에 영향을 줄 수 있는 변경은
PR 설명과 관련 문서에 남긴다.

---

# 29. 문서 변경

Architecture 또는 Contract가 바뀌었다면
관련 문서도 함께 최신 상태로 유지한다.

예:

```text
Architecture 변경
→ architecture.md

API 변경
→ api-contract.md

중요 Decision 변경
→ decision-log.md
```

단순 구현 세부사항까지 모두 ADR로 만들 필요는 없다.

---

# 30. Branch Protection

GitHub에서 가능하면 `main` Branch Protection을 설정한다.

권장:

```text
Pull Request를 통해서만 Merge

최소 1명 Review

Force Push 금지
```

학생 프로젝트 규모이므로
복잡한 Enterprise 승인 절차까지 설정할 필요는 없다.

팀의 GitHub 권한과 사용 환경에 맞게 적용한다.

---

# 31. CI

CI는 향후 추가할 수 있다.

우선순위 예:

```text
Android Debug Build

Android Unit Test

Backend Test
```

CI가 아직 없다고 해서 개발을 중단하지 않는다.

초기에는 각 PR에서 실행한 Build / Test 결과를
PR 설명에 기록한다.

---

# 32. 권장 병렬 개발 흐름

공통 기반 준비:

```text
main
 ↓
feature/analysis-contract
 ↓
공통 Pose / Analysis Contract 구현
 ↓
PR
 ↓
Review
 ↓
main Merge
```

이후:

```text
main
 ├─ feature/squat-analysis
 ├─ feature/lunge-analysis
 ├─ feature/pushup-analysis
 ├─ feature/plank-analysis
 └─ feature/auth-api
```

각 팀원은 최신 main 기준으로 작업을 시작한다.

---

# 33. 공통 Contract 변경이 필요한 경우

예를 들어 Squat 개발 중:

```text
PoseFrame에 필요한 정보가 없음
```

이라고 판단되더라도
Squat Branch에서 바로 PoseFrame을 수정하지 않는다.

권장 흐름:

```text
문제 확인

↓

변경 제안

↓

공통 Contract 검토

↓

별도 Contract 변경

↓

main Merge

↓

Squat Branch에 최신 main 반영
```

---

# 34. 작업 완료 기본 흐름

```text
코드 작성

↓

Build / Test

↓

git status

↓

git diff

↓

git add

↓

git commit

↓

git push

↓

Pull Request

↓

Review

↓

Merge

↓

main pull
```

---

# 35. 핵심 규칙 요약

```text
main에서 직접 기능 개발하지 않는다.

최신 main에서 Feature Branch를 만든다.

하나의 Branch와 PR에는 하나의 주요 목적을 담는다.

공통 Contract는 기능 Branch에서 임의로 바꾸지 않는다.

Commit 전에 git status와 변경 파일을 확인한다.

AI Agent는 요청 없이 commit / push하지 않는다.

PR에는 변경 내용과 Test 결과를 작성한다.

최소 1명의 Review를 권장한다.

공통 Contract / API / Security 변경은 특히 Review한다.

rebase를 필수로 사용하지 않는다.

작업 중 main 반영은 merge origin/main을 기본으로 사용할 수 있다.

Conflict에서 다른 사람의 변경을 임의로 삭제하지 않는다.

reset --hard / force push 같은 위험한 명령을 임의로 사용하지 않는다.

Merge 후 최신 main을 다시 받는다.
```