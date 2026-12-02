> 2026-11-17 회원용 티그리스 GPT 연동: [동의·피드백 API 및 실행 방법](tigris-member-feedback.ko.md), [검증 상태](tigris-feedback-report-2026-11-17.ko.md)를 확인하세요. 과거의 합성 전용/일반 회원 미구현 설명과 구분합니다.

> 2026-11-16 결함 수정: 이메일 코드 확인은 **200 + verificationTicket**을 반환하며, 가입 요청에 같은 증표가 필요합니다. 아래의 이전 204/email+password 설명과 달라진 최신 계약은 [수정 계약](audit-fix-contract.ko.md)을 우선 적용합니다. Android 토큰 갱신·프로필/시간 검증 정책도 해당 문서에 명시합니다.

통합본의 세트·각도 추가 필드와 목록/상세 응답 차이는 [상세 저장 계약](integrated-record-contract.md)을 확인합니다.

> 2026-11-16 통합본: 기본 DB는 PostgreSQL, 마이그레이션은 Flyway, 로컬 메일은 Mailpit입니다. 최신 실행 방법과 추가 계약은 [통합 안내](integration-guide.ko.md)를 참고하세요. 아래의 이전 H2 기본값·DBMS TBD 설명은 과거 상태입니다.

# S-care API Contract

> 2026-11-19 시제품 업그레이드 브랜치: 가입 코드 발송의 204 상태를 유지하고 시간 헤더를 추가한다. 비밀번호 복구의 공개 요청경로 2개, 소유자 전용 기록 점수·상세 옵트인 필드를 추가한다. 루틴 경로는 프로젝트 범위에서 제외한다. 정확한 형식과 호환성은 [업그레이드 안내](prototype-upgrade-2026-11-19.ko.md)를 본다.

> 2026-11-17 Cloud 배포 준비: `GET /status/live`는 인증 없이 `200 {"status":"UP"}`만 반환하는 프로세스 상태 경로입니다. DB·SMTP·AI 종합 상태를 보장하지 않습니다. 기존 사용자 API 계약은 유지하며, GCP 프로필에서는 Swagger/OpenAPI 제공을 비활성화합니다. [배포 안내](gcp-deployment.ko.md).

이 문서는 S-care Android Application과 Backend 사이의
HTTP API Contract를 정의한다.

목표는 Android와 Backend 담당자가 독립적으로 개발하더라도
동일한 Endpoint, 데이터 형식, 인증 규칙을 사용하도록 하는 것이다.

Backend 내부 Entity 구조는 이 문서의 API DTO와 동일할 필요가 없다.

---

> 2026-11-09 최신화: 이 문서는 **팀 계약 승인 상태**와 **현재 코드 관측**을 분리한다.
> 기존 FIXED/PROVISIONAL/TBD 표시는 이번 문서 작업에서 승격하지 않았다.
> 아래 각 절의 과거 합의 대기 항목이 구현 부재를 뜻하지는 않는다. 현재 DTO/Endpoint 관측은 §44,
> 신규 루틴 기능 요구는 §45를 따른다. 구현/검증 증거는 [현재 현황](current-implementation-status.md).

# 1. Contract 상태

이 문서에서는 결정 상태를 다음과 같이 구분한다.

```text
FIXED
→ 팀 공통 Contract로 사용 가능
→ 구현 가능

PROVISIONAL
→ 큰 방향은 합의되었으나 세부사항 추가 결정 필요

TBD
→ 아직 결정되지 않음
→ AI Agent 또는 개발자가 임의로 확정하지 않음
```

`TBD` 항목이 실제 기능 구현에 반드시 필요하면
구현 전에 팀에서 먼저 결정한다.

---

# 2. 기본 API Prefix

Status:

```text
FIXED
```

모든 API의 기본 Prefix:

```text
/api/v1
```

예:

```text
POST /api/v1/auth/signup

POST /api/v1/auth/login

GET /api/v1/users/me

POST /api/v1/exercise-records
```

---

# 3. 데이터 형식

Status:

```text
FIXED
```

기본 데이터 형식:

```text
Content-Type: application/json
```

JSON Field Naming:

```text
camelCase
```

예:

```json
{
  "exerciseType": "SQUAT",
  "repetitionCount": 10,
  "holdDurationMs": null
}
```

---

# 4. 시간 규칙

Status:

```text
FIXED
```

API의 실제 DateTime은:

```text
ISO-8601
UTC
```

형식을 사용한다.

예:

```text
2026-09-27T09:30:00Z
```

대표 Field:

```text
startedAt
endedAt
createdAt
```

시간 길이는 Millisecond 단위를 사용한다.

예:

```text
durationMs
holdDurationMs
```

`PoseFrame.timestampMs`와 API DateTime을 혼동하지 않는다.

```text
PoseFrame.timestampMs
→ Android 분석용 Monotonic Timestamp

startedAt / endedAt
→ 실제 UTC DateTime
```

---

# 5. ExerciseType

Status:

```text
FIXED
```

Android와 Backend는 다음 값을 동일하게 사용한다.

```text
SQUAT
LUNGE
PUSH_UP
PLANK
```

다른 이름을 임의로 사용하지 않는다.

예:

```text
PUSHUP
SQUATS
PLANKING
```

---

# 6. 분석 책임

Status:

```text
FIXED
```

자세 분석은 Android 기기 내부에서 수행한다.

Android:

```text
CameraX

MediaPipe Pose

PoseFrame

관절 / 위치 계산

Exercise Phase

Repetition Count

Hold Duration

Realtime Feedback

ExerciseSessionSummary 생성
```

Backend:

```text
Authentication

User

Exercise Record

향후 Goal

Persistent Storage
```

---

# 7. 서버로 전송하지 않는 데이터

Status:

```text
FIXED
```

Backend로 다음 데이터를 지속적으로 전송하거나 저장하지 않는다.

```text
운동 Video

Camera Raw Frame

Camera Image Sequence

PoseLandmarkerResult

Raw MediaPipe Landmark Sequence

PoseFrame Sequence

Frame별 Pose 데이터
```

운동 종료 후 필요한 Session Summary만 API로 전송한다.

---

# 8. Authentication 방식

Status:

```text
FIXED
```

초기 인증 방식:

```text
Spring Security
+
JWT Access Token
```

인증이 필요한 요청:

```text
Authorization: Bearer <access-token>
```

Backend는 Request Body의 `userId`를
사용자 인증 근거로 사용하지 않는다.

사용자 식별은 JWT 인증 결과를 기준으로 한다.

---

# 9. Refresh Token

> 코드 관측: 현재 Backend에는 재발급/Rotation/로그아웃 및 Refresh Token 저장이 구현되어 있다(§44). 아래 TBD는 공동 계약 승인 상태다. Android 자동 refresh/영구 토큰 보관은 구현되지 않았다.

Status:

```text
TBD
```

공동 승인 상태는 TBD로 보존한다. 실제 Backend에는 Refresh Token 저장·Rotation·만료·로그아웃이 이미 구현되어 있다.
현재 관측값은 §44에 관리한다. 운영 수명주기·Android 인증 복원과 공통 계약 승인 여부는 별도 검토한다.

---

# 10. Signup API

> 코드 관측: 현재 구현은 email/password 요청과 UserProfileResponse 응답이다(§44). 아래 필드 결정 대기 문구는 공동 계약 이력이며 가입 코드 부재를 뜻하지 않는다.

Endpoint:

```text
POST /api/v1/auth/signup
```

Endpoint Status:

```text
FIXED
```

Signup Credential의 구체적인 Field:

```text
TBD
```

현재 SignupRequest는 email/password이며 201 UserProfileResponse를 반환한다(§44).
필드의 공동 승인 상태 TBD는 유지하되 이미 구현된 가입을 다시 개발하지 않는다.
아래는 향후 계약 공동 검토 항목이다.

```text
사용자 Login Identifier

필수 회원가입 Field

Password 정책

중복 사용자 판단 기준

Signup Response
```

---

# 11. Login API

> 코드 관측: 현재 구현은 email/password → accessToken/refreshToken/tokenType이다(§44). 과거 accessToken-only 최소 형태와 현재 전체 응답을 혼동하지 않는다.

Endpoint:

```text
POST /api/v1/auth/login
```

Endpoint Status:

```text
FIXED
```

Login Request Field:

```text
TBD
```

Login 성공 시 최소 요구사항:

```text
JWT Access Token 반환
```

Response의 구체 Field:

```text
PROVISIONAL
```

현재 TokenResponse 형태(구현 관측):

```json
{
  "accessToken": "<access-token>",
  "refreshToken": "<refresh-token>",
  "tokenType": "Bearer"
}
```

userId/expiresIn은 실제 응답에 없다. PROVISIONAL 승인 상태를 구현 관측만으로 변경하지 않는다.

---

# 12. User API

Status:

```text
FIXED (현재 구현된 필드 및 Endpoint)
```

모든 User API는 `Authorization: Bearer <access-token>`이 필요하다.
사용자는 JWT Authentication으로 식별하며 Request Body로 사용자 ID를 받지 않는다.
인증 실패는 `401 Unauthorized`, 탈퇴한 사용자의 접근은
`403 Forbidden` (`USER_WITHDRAWN`)으로 처리한다.
오류 응답은 29절의 공통 Error Response 형식을 사용한다.

현재 구현된 Endpoint 요약:

| Method | Endpoint | 성공 Status | Response Body |
|---|---|---|---|
| `GET` | `/api/v1/users/me` | `200 OK` | `UserProfileResponse` |
| `PATCH` | `/api/v1/users/me` | `200 OK` | 수정된 `UserProfileResponse` |
| `PATCH` | `/api/v1/users/me/password` | `204 No Content` | 없음 |
| `DELETE` | `/api/v1/users/me` | `204 No Content` | 없음 |

## 12.1. UserProfileResponse

프로필 조회 및 수정 성공 시 반환하는 모델이다.

| Field | Type | Nullable | 설명 |
|---|---|---:|---|
| `id` | Long | No | 서버에서 생성한 사용자 ID; JSON Number |
| `email` | String | No | 사용자 이메일 |
| `nickname` | String | Yes | 닉네임 |
| `gender` | String / Enum | Yes | `MALE`, `FEMALE`, `NONE` |
| `height` | Double | Yes | 키 (cm) |
| `weight` | Double | Yes | 체중 (kg) |
| `birthDate` | String / Date | Yes | 생년월일; `yyyy-MM-dd` |
| `status` | String / Enum | No | `ACTIVE`, `WITHDRAWN` |
| `provider` | String / Enum | No | `LOCAL`, `KAKAO`, `GOOGLE` |
| `createdAt` | ISO-8601 UTC | No | 사용자 생성 시간 |
| `updatedAt` | ISO-8601 UTC | No | 사용자 최종 수정 시간; JPA Auditing으로 관리 |
| `role` | String / Enum | No | 현재 구현의 기존 응답 필드; `ROLE_USER`, `ROLE_ADMIN` |

`createdAt`과 `updatedAt`은 JPA Auditing으로 관리하며 null을 반환하지 않는다.
사용자 생성 시 두 필드는 동일한 시각으로 초기화한다.
사용자 데이터 변경이 DB에 반영될 때 `updatedAt`을 갱신하고 `createdAt`은 유지한다.
프로필 수정 응답에는 DB 반영 후 갱신된 `updatedAt`을 반환한다.
실제 데이터 변경이 없는 요청은 수정 시간을 갱신하지 않는다.
두 필드는 UTC 기준 ISO-8601 문자열(`Z` 접미사)로 반환한다.
기존 응답의 `role`은 호환성을 위해 명세에 유지한다.
`password`, `providerId`는 응답에 포함하지 않는다.

## 12.2. 내 프로필 조회

Endpoint:

```text
GET /api/v1/users/me
```

Request Body는 없다.
성공 시 `200 OK`와 `UserProfileResponse`를 반환한다.
응답 스키마는 12.1절을 따르며 `createdAt`, `updatedAt`을 모두 포함한다.

성공 응답 예시 (`Content-Type: application/json`):

```json
{
  "id": 1,
  "email": "user@example.com",
  "nickname": "scare-user",
  "gender": "FEMALE",
  "height": 165.5,
  "weight": 60.2,
  "birthDate": "1995-05-10",
  "status": "ACTIVE",
  "provider": "LOCAL",
  "createdAt": "2026-09-27T09:30:00Z",
  "updatedAt": "2026-10-05T09:30:00Z",
  "role": "ROLE_USER"
}
```

---

# 13. User 관리 API

Status:

```text
FIXED (현재 구현 기준)
```

## 13.1. 프로필 수정

Endpoint:

```text
PATCH /api/v1/users/me
```

Request: `ProfileUpdateRequest`

| Field | Type | Required | 설명 |
|---|---|---:|---|
| `nickname` | String / null | No | 최대 255자 |
| `gender` | String / Enum / null | No | `MALE`, `FEMALE`, `NONE` |
| `height` | Double / null | No | 키 (cm) |
| `weight` | Double / null | No | 체중 (kg) |
| `birthDate` | String / Date / null | No | 생년월일; `yyyy-MM-dd` |

필드를 생략하거나 `null`로 전달하면 기존 값을 유지한다.
`null`은 저장된 값을 삭제하는 의미가 아니다. 빈 객체 `{}`도 허용한다.
현재 구현은 키·체중의 범위 및 생년월일의 과거 여부를 검증하지 않는다.
이 API로 이메일, 비밀번호, 계정 상태 또는 인증 제공자를 변경하지 않는다.

Request 예시:

```json
{
  "nickname": "scare-user",
  "gender": "FEMALE",
  "height": 165.5,
  "weight": 60.2,
  "birthDate": "1995-05-10"
}
```

성공: `200 OK`, `Content-Type: application/json`

Response: `UserProfileResponse` (12.1절의 공통 응답 스키마; `createdAt`, `updatedAt` 포함)

```json
{
  "id": 1,
  "email": "user@example.com",
  "nickname": "scare-user",
  "gender": "FEMALE",
  "height": 165.5,
  "weight": 60.2,
  "birthDate": "1995-05-10",
  "status": "ACTIVE",
  "provider": "LOCAL",
  "createdAt": "2026-09-27T09:30:00Z",
  "updatedAt": "2026-10-05T09:30:00Z",
  "role": "ROLE_USER"
}
```

실패: `400 Bad Request`, `code: VALIDATION_ERROR`

- 닉네임이 255자를 초과하는 경우
- 지원하지 않는 `gender`, 잘못된 날짜 형식 또는 잘못된 JSON을 전달한 경우

## 13.2. 비밀번호 변경

Endpoint:

```text
PATCH /api/v1/users/me/password
```

Request: `PasswordChangeRequest`

| Field | Type | Required | 설명 |
|---|---|---:|---|
| `currentPassword` | String | Yes | 현재 비밀번호; null, 빈 문자열, 공백만 있는 값 불가 |
| `newPassword` | String | Yes | 8~20자; 영문 대문자·소문자, 숫자, 특수문자를 각각 포함 |

`newPassword`는 공백을 제외한 출력 가능한 ASCII 문자 (`!`~`~`)만 허용한다.
현재 비밀번호와 동일한 새 비밀번호는 허용하지 않는다.
현재 비밀번호에 새 비밀번호 형식 정책을 소급 적용하지 않는다.
이 정책은 비밀번호 변경 요청의 현재 구현 기준이며,
10절의 Signup Credential 정책을 새로 확정하는 의미는 아니다.

Request 예시:

```json
{
  "currentPassword": "Current1!",
  "newPassword": "Changed2@"
}
```

성공:

```http
HTTP/1.1 204 No Content
```

Response Body는 없다. `{}` 또는 `null` JSON을 반환하지 않는다.
비밀번호를 해시하여 저장하고 해당 사용자의 모든 기기 Refresh Token을 삭제한다.
현재 구현은 비밀번호 변경으로 기존 Access Token을 즉시 폐기하지 않는다.
이 동작은 User 관리 구현 기준이며 9절의 Refresh Token 전체 정책은 별도 확정 대상이다.

실패 (`400 Bad Request`):

| code | 케이스 | message |
|---|---|---|
| `VALIDATION_ERROR` | 필수 필드 누락/null/공백, 새 비밀번호 형식 오류 또는 잘못된 JSON | `Request validation failed.` |
| `PASSWORD_MISMATCH` | 현재 비밀번호 불일치, UTF-8 기준 72바이트 초과 또는 저장된 비밀번호가 없는 계정 | `현재 비밀번호가 일치하지 않습니다.` |
| `PASSWORD_UNCHANGED` | 새 비밀번호가 현재 비밀번호와 동일 | `이전 비밀번호와 동일합니다` |

실패 응답 예시:

```json
{
  "code": "PASSWORD_UNCHANGED",
  "message": "이전 비밀번호와 동일합니다",
  "timestamp": "2026-10-05T09:30:00Z"
}
```

실패 시 저장된 비밀번호와 Refresh Token은 변경하지 않는다.

## 13.3. 회원 탈퇴

Endpoint:

```text
DELETE /api/v1/users/me
```

Request Body는 없다.

성공:

```http
HTTP/1.1 204 No Content
```

Response Body는 없다. `{}` 또는 `null` JSON을 반환하지 않는다.
사용자 데이터를 물리 삭제하지 않고 `status`를 `WITHDRAWN`으로 변경하며,
해당 사용자의 모든 Refresh Token을 삭제한다.
탈퇴 이후 로그인 및 User API 접근은 `403 Forbidden` (`USER_WITHDRAWN`)이다.
이미 탈퇴한 사용자가 탈퇴 API를 다시 호출해도 `403 Forbidden`을 반환한다.

---


# 14. 운동 기록 생성

Endpoint:

```text
POST /api/v1/exercise-records
```

Status:

```text
FIXED
```

운동 Session 종료 후 Android가
최종 운동 결과를 Backend에 전송한다.

입력의 출발점:

```text
ExerciseSessionSummary
        ↓
Mapper
        ↓
ExerciseRecordCreateRequest
```

Android 내부 Domain Model 자체를
Network Request 객체로 직접 사용하지 않는다.

---

# 15. ExerciseRecordCreateRequest

현재 기본 Contract:

```json
{
  "exerciseType": "SQUAT",
  "startedAt": "2026-09-27T09:20:00Z",
  "endedAt": "2026-09-27T09:30:00Z",
  "durationMs": 600000,
  "repetitionCount": 10,
  "holdDurationMs": null,
  "score": null,
  "feedbackCodes": [
    "KNEE_INWARD"
  ]
}
```

Field:

| Field | Type | Required | 설명 |
|---|---|---:|---|
| `exerciseType` | String / Enum | Yes | 운동 종류 |
| `startedAt` | ISO-8601 UTC | Yes | 운동 시작 시간 |
| `endedAt` | ISO-8601 UTC | Yes | 운동 종료 시간 |
| `durationMs` | Long | Yes | 전체 운동 시간 |
| `repetitionCount` | Integer / null | Conditional | 반복 운동 횟수 |
| `holdDurationMs` | Long / null | Conditional | 유지 운동 시간 |
| `score` | Integer / null | No | 최종 운동 점수 |
| `feedbackCodes` | String Array | No | Session 대표 Feedback |

---

# 16. 운동별 필드 유효성

Status:

```text
FIXED
```

| ExerciseType | repetitionCount | holdDurationMs |
|---|---|---|
| `SQUAT` | Required | `null` |
| `LUNGE` | Required | `null` |
| `PUSH_UP` | Required | `null` |
| `PLANK` | `null` | Required |

따라서:

```text
Plank:
repetitionCount = null
```

이며:

```text
repetitionCount = 0
```

으로 의미 없는 값을 강제로 표현하지 않는다.

반복 운동에서도:

```text
holdDurationMs = null
```

을 사용한다.

`0`과 `null`의 의미를 구분한다.

---

# 17. Exercise Record Validation

Backend는 Android의 값을 그대로 신뢰하지 않고
Contract 수준의 Validation을 수행한다.

공통:

```text
exerciseType
→ 지원 ExerciseType이어야 함

startedAt
→ Required

endedAt
→ Required

endedAt
→ startedAt보다 이전일 수 없음

durationMs
→ 0 이상
```

반복 운동:

```text
repetitionCount
→ Required
→ 0 이상

holdDurationMs
→ null
```

Plank:

```text
repetitionCount
→ null

holdDurationMs
→ Required
→ 0 이상
```

---

# 18. durationMs 규칙

Status:

```text
FIXED
```

`durationMs`는 운동 Session 전체 경과 시간이다.

Plank의:

```text
holdDurationMs
```

와 동일한 의미가 아니다.

예:

```text
운동 Session 전체 시간:
durationMs = 120000

실제 올바른 Plank 유지 시간:
holdDurationMs = 90000
```

두 값은 다를 수 있다.

---

# 19. Score

Score 기능 자체:

```text
FIXED
```

즉 S-care는 향후 운동 결과를 점수로 제공한다.

하지만 다음 내용은:

```text
TBD
```

이다.

```text
계산 공식

점수 범위

감점 방식

운동별 Weight

최소 / 최대값
```

API의 `score`는 현재 Nullable이다.

예:

```json
{
  "score": null
}
```

Score 공식이 확정되기 전까지
Backend가 자체적으로 Score를 계산하지 않는다.

---

# 20. FeedbackCodes

Status:

```text
PROVISIONAL
```

운동 결과에는 Session에서 의미 있는
Feedback Code 목록을 포함할 수 있다.

예:

```json
{
  "feedbackCodes": [
    "KNEE_INWARD",
    "TRUNK_LEAN"
  ]
}
```

Backend에는 최종 사용자 문장보다
안정적인 `FeedbackCode`를 저장하는 방향을 사용한다.

예:

```text
KNEE_INWARD
```

을 저장하고:

```text
"무릎이 안쪽으로 모였습니다."
```

같은 Android 사용자 표시 문장을
API Contract로 사용하지 않는다.

전체 FeedbackCode 목록은 운동 Analyzer 구현과 함께 확장한다.

---

# 21. FeedbackCode Versioning 원칙

새 FeedbackCode가 추가되는 것은 허용할 수 있다.

기존 Code의 의미를 변경하거나 이름을 바꾸는 것은
Android와 Backend 모두에 영향을 줄 수 있으므로
공통 Contract 변경으로 취급한다.

지양:

```text
KNEE_INWARD
→ BAD_KNEE
```

단순 Rename도 API 호환성에 영향을 줄 수 있다.

---

# 22. Exercise Record 생성 Response

> 코드 관측: 현재 구현은 201 + Long recordId를 포함한 전체 ExerciseRecordResponse다(§44). 아래 PROVISIONAL은 공동 승인 상태이며 과거 ID-only 후보와 현재 전체 응답을 혼동하지 않는다.

Status:

```text
PROVISIONAL
```

생성 성공:

```text
201 Created
```

현재 Controller는 Location과 전체 ExerciseRecordResponse를 반환한다.
recordId는 Long JSON Number이며 응답 필드 목록은 §44를 따른다.
과거 ID-only 문자열 예시를 현재 응답으로 사용하지 않는다. PROVISIONAL은 공동 승인 상태로 보존한다.

---

# 23. 운동 기록 목록 조회

Endpoint:

```text
GET /api/v1/exercise-records
```

Status:

```text
FIXED
```

현재 로그인한 사용자의 기록만 조회한다.

다른 사용자의 Record를 반환하지 않는다.

---

# 24. Pagination

> 코드 관측: 현재 구현은 0-based page, 기본 size=20, 1~100, startedAt DESC/id DESC 및 content/page/size/totalElements/totalPages다(§44). 아래 TBD는 공동 승인 상태로 보존한다.

Pagination 사용 방향:

```text
FIXED
```

세부 Contract:

```text
TBD
```

구현 전에 다음을 확정해야 한다.

```text
page가 0-based인지 1-based인지

default size

maximum size

default sort

Response Page 구조

추가 Filter
```

이 값들은 실제 Record 화면 요구사항과 함께 확정한다.

Pagination Contract가 확정되지 않은 상태에서
Backend와 Android가 서로 다른 규칙을 임의로 구현하지 않는다.

---

# 25. 운동 기록 Filter

> 코드 관측: 현재 Controller에 날짜·운동 종류 필터는 없다. 아래 항목은 후속 후보다.

다음 Filter는 후보이며 현재 확정하지 않는다.

```text
exerciseType

startDate

endDate
```

Status:

```text
TBD
```

운동 기록 화면 요구사항을 확인한 뒤 추가한다.

---

# 26. 운동 기록 상세 조회

Endpoint:

```text
GET /api/v1/exercise-records/{recordId}
```

Status:

```text
FIXED
```

Backend는 현재 인증된 사용자가
해당 Record의 Owner인지 확인해야 한다.

단순히 `recordId`를 알고 있다는 이유로
다른 사용자의 운동 기록을 조회할 수 없어야 한다.

---

# 27. Exercise Record Response

> 코드 관측: 현재 DTO 필드는 §44 관측값을 따른다. 아래 PROVISIONAL과 최종 결정 문구는 공동 승인 상태이며 DTO 미구현을 의미하지 않는다.

Status:

```text
PROVISIONAL
```

기본적으로 다음 정보를 반환할 수 있다.

```text
recordId

exerciseType

startedAt

endedAt

durationMs

repetitionCount

holdDurationMs

score

feedbackCodes

createdAt
```

현재 ExerciseRecordResponse 구현은 §44에 정리한다. PROVISIONAL은 공동 승인 상태이며 DTO가 없다는 뜻이 아니다.

단, 운동별 `repetitionCount` / `holdDurationMs` 규칙은
생성 Request와 동일하게 유지한다.

---

# 28. 운동 기록 수정 / 삭제

현재 다음 Endpoint는 정의하지 않는다.

```text
PATCH /api/v1/exercise-records/{recordId}

DELETE /api/v1/exercise-records/{recordId}
```

Status:

```text
TBD
```

실제 요구사항이 생겼을 때 추가한다.

---

# 29. Error Response

공통 Error Response 방향:

```text
FIXED
```

현재 구현은 `ErrorResponse`를 사용하며,
User API의 Validation, Business Error 및 인증 오류에 동일한 JSON 형식을 반환한다.
오류의 HTTP Status는 응답 상태 코드로 전달하며 JSON Body에 별도 `status` 필드는 없다.

| Field | Type | Nullable | 설명 |
|---|---|---:|---|
| `code` | String | No | Client가 오류를 구분하는 Error Code |
| `message` | String | No | 오류 설명; UI 분기 기준으로 사용하지 않음 |
| `timestamp` | ISO-8601 UTC | No | 서버에서 오류 응답을 생성한 시간 |

`400 Bad Request` 응답 예시 (`Content-Type: application/json`):

```json
{
  "code": "VALIDATION_ERROR",
  "message": "Request validation failed.",
  "timestamp": "2026-09-27T09:30:00Z"
}
```

현재 구현은 필드별 오류 목록이나 `details`를 반환하지 않는다.
향후 `details`를 추가한다면 정확한 Schema를 먼저 확정한다.

---

# 30. Error Code

Client가 오류를 안정적으로 구분할 수 있도록
문자열 Error Code를 사용한다.

예:

```text
VALIDATION_ERROR

AUTH_INVALID_CREDENTIALS

AUTH_TOKEN_EXPIRED

USER_ALREADY_EXISTS

EXERCISE_RECORD_NOT_FOUND
```

전체 Error Code 목록은 기능 구현 과정에서 확장한다.

현재 User API에서 사용하는 오류 규격:

| HTTP Status | code | 발생 조건 | message |
|---|---|---|---|
| `400 Bad Request` | `VALIDATION_ERROR` | 프로필/비밀번호 요청 검증 실패, JSON 파싱 실패 또는 필수 Request Body 누락 | `Request validation failed.` |
| `400 Bad Request` | `PASSWORD_MISMATCH` | 현재 비밀번호 불일치, UTF-8 기준 72바이트 초과 또는 저장된 비밀번호 없음 | `현재 비밀번호가 일치하지 않습니다.` |
| `400 Bad Request` | `PASSWORD_UNCHANGED` | 새 비밀번호가 현재 비밀번호와 동일 | `이전 비밀번호와 동일합니다` |
| `401 Unauthorized` | `AUTH_REQUIRED` | 인증 정보 없음 | `A valid access token is required.` (Security), `Authentication is required.` (Service) |
| `401 Unauthorized` | `AUTH_INVALID_TOKEN` | 유효하지 않은 Access Token | `Token is invalid.` 또는 `A valid access token is required.` |
| `401 Unauthorized` | `AUTH_TOKEN_EXPIRED` | JWT 만료 | `Token has expired.` |
| `401 Unauthorized` | `AUTH_INVALID_CREDENTIALS` | JWT가 가리키는 사용자가 존재하지 않음 | `User no longer exists.` |
| `403 Forbidden` | `USER_WITHDRAWN` | 탈퇴한 사용자의 User API 접근 | `Withdrawn users cannot access user APIs.` |
| `403 Forbidden` | `AUTH_FORBIDDEN` | Spring Security에서 접근 거부 | `Access is forbidden.` |
| `409 Conflict` | `RESOURCE_CONFLICT` | DB 무결성 제약 위반 | `Resource conflicts with existing data.` |
| `500 Internal Server Error` | `INTERNAL_SERVER_ERROR` | 예상하지 못한 서버 오류 | `An unexpected error occurred.` |

`409`와 `500`은 공통 예외 처리 규격이며 정상적인 User 관리 흐름의 성공 응답이 아니다.
인증 검사는 Controller의 요청 검증보다 먼저 수행하므로,
인증 정보 없이 잘못된 Body를 보내면 `400` 대신 `401`을 반환할 수 있다.

사용자 UI가 Backend의 자유로운 `message` 문자열만을 기준으로
오류를 판별하게 만들지 않는다.

---

# 31. HTTP Status

기본 HTTP 의미를 따른다.

```text
200 OK
→ 정상 조회 / 처리

201 Created
→ Resource 생성

204 No Content
→ 성공했지만 Response Body 없음

400 Bad Request
→ 잘못된 Request / Validation

401 Unauthorized
→ Authentication 실패

403 Forbidden
→ 권한 없음

404 Not Found
→ Resource 없음

409 Conflict
→ 중복 등 Resource Conflict

500 Internal Server Error
→ 예상하지 못한 Server Error
```

Business Error를 항상 `200 OK`로 반환하지 않는다.

---

# 32. 사용자 Resource Ownership

Status:

```text
FIXED
```

사용자 소유 Resource는 JWT Authentication으로
현재 사용자를 식별한다.

운동 기록 생성 Request에 다음과 같은 Field를 넣지 않는다.

```json
{
  "userId": 1
}
```

Backend가 인증 정보에서 소유자를 결정한다.

---

# 33. Security 기본 규칙

API Contract 수준에서 다음을 고정한다.

```text
Password는 Response에 포함하지 않는다.

JWT 전체 문자열을 Log에 기록하지 않는다.

Authorization Header를 Log에 기록하지 않는다.

인증이 필요한 Resource는 Authentication을 확인한다.

사용자 소유 Resource는 Authorization도 확인한다.
```

세부 Spring Security 구현은 Backend Architecture에서 결정한다.

---

# 34. Android Domain과 Network DTO 분리

Android 내부:

```text
ExerciseSessionSummary
```

Network:

```text
ExerciseRecordCreateRequest
```

Backend:

```text
ExerciseRecordRequest / Response DTO
```

Database:

```text
ExerciseRecordEntity
```

각 Layer Model을 하나의 Class로 공유하지 않는다.

---

# 35. FrameAnalysisResult 전송 금지

다음 실시간 Model은 Backend Record Request가 아니다.

```text
FrameAnalysisResult
```

Frame마다 다음 데이터를 전송하지 않는다.

```text
trackingStatus

phase

현재 PoseFrame

현재 Landmark

Debug Metrics
```

운동 종료 후 Session Summary만 저장한다.

---

# 36. Metrics

Analyzer 내부의 Debug / 계산 Metrics:

```text
leftKneeAngle

rightKneeAngle

bodyAlignmentAngle
```

등을:

```text
Map<String, Float>
```

형태 그대로 API에 전송하지 않는다.

추후 특정 Metric을 기록으로 저장할 필요가 생기면
명시적인 API Field로 추가할지 별도로 결정한다.

Status:

```text
TBD
```

---

# 37. Goal API

목표 설정 기능은 제품 요구사항에 포함될 수 있지만
초기 API Contract에서는 아직 구체화하지 않는다.

Status:

```text
TBD
```

후보 기능:

```text
목표 생성

목표 조회

진행 상황 조회

목표 수정
```

Auth / User / Exercise Record가 안정화된 뒤 설계한다.

---

# 38. Logout API

> 코드 관측: 현재 POST /api/v1/auth/logout은 refreshToken JSON을 받아 해당 토큰을 삭제하고 204를 반환한다. Android도 연결되어 있다(§44). 아래 TBD는 계약 승인 이력이다.

Status:

```text
TBD
```

Refresh Token 정책과 연결될 수 있으므로
Token Lifecycle 결정 이후 확정한다.

---

# 39. API 변경 절차

API Contract는 Android와 Backend의 공동 Contract이다.

변경 흐름:

```text
변경 필요 발견

↓

영향받는 Android / Backend 확인

↓

docs/api-contract.md 변경 제안

↓

Review

↓

Contract 확정

↓

Android / Backend 구현
```

Backend Entity 편의를 위해 API를 일방적으로 변경하지 않는다.

Android 내부 Domain 구조 때문에도
API를 일방적으로 변경하지 않는다.

---

# 40. Breaking Change

다음 변경은 Breaking Change가 될 수 있다.

```text
Endpoint 변경

HTTP Method 변경

기존 Field 삭제

Field 이름 변경

Field Type 변경

ExerciseType 이름 변경

FeedbackCode 이름 변경

null 규칙 변경

Authentication 방식 변경
```

다른 Feature Branch에 미치는 영향을 확인한 후 진행한다.

---

# 41. 구현 전 반드시 추가 확정할 항목

다음 기능을 실제 구현하기 전에 관련 Contract를 먼저 확정한다.

Authentication 구현 전:

```text
Login Identifier

Signup Request

Login Request

Password 정책

User ID 표현

Token Expiration
```

Record 목록 구현 전:

```text
Pagination page 기준

Default Page Size

Maximum Page Size

Sort

Response Shape
```

Score 구현 전:

```text
Score 범위

계산 공식

운동별 계산 방식
```

Goal 구현 전:

```text
Goal Domain

Endpoint

Request / Response
```

---

# 42. 현재 FIXED Contract 요약

현재 팀 공통으로 확정해서 사용할 수 있는 사항:

```text
API Prefix
→ /api/v1

JSON
→ camelCase

DateTime
→ ISO-8601 / UTC

Duration
→ Millisecond

ExerciseType
→ SQUAT
→ LUNGE
→ PUSH_UP
→ PLANK

Pose Analysis
→ Android On-device

영상 저장
→ 하지 않음

Raw Pose / Frame 전송
→ 하지 않음

Authentication
→ JWT Access Token 우선

Auth Header
→ Authorization: Bearer <token>

User Profile 조회 / 수정
→ GET /api/v1/users/me
→ PATCH /api/v1/users/me

비밀번호 변경
→ PATCH /api/v1/users/me/password
→ 204 No Content

회원 탈퇴
→ DELETE /api/v1/users/me
→ 204 No Content

Exercise Record 생성
→ POST /api/v1/exercise-records

Repeated Exercise
→ repetitionCount Required
→ holdDurationMs null

Plank
→ repetitionCount null
→ holdDurationMs Required

Score
→ 현재 Nullable

사용자 소유권
→ JWT Authentication에서 결정

실시간 FrameAnalysisResult
→ Backend에 전송하지 않음

운동 종료 Session Summary
→ Backend Record Request로 변환
```

---

# 43. 현재 TBD 요약

```text
Signup Credential Field

Password Policy

Token Expiration

Refresh Token

Logout

Pagination 상세 Contract

Exercise Record 목록 Response Shape

Record Filter

Score 계산 공식

전체 FeedbackCode 목록

Debug Metric 저장 여부

Goal API

운동 기록 수정 / 삭제
```

TBD 항목은 AI Agent가 임의로 확정하지 않는다.


# 44. 현재 구현 관측 — 계약 승인 상태와 별도

기준 2026-11-09 / main `72382a5`. Controller·Service·DTO·테스트를 확인했다.
이는 기존 PROVISIONAL/TBD를 FIXED로 바꾸는 승인이 아니며, 기존 호출자를 변경하는 신규 계약도 아니다.

## Auth

| Method / 경로 | 실제 요청 | 성공 응답 |
|---|---|---|
| POST /api/v1/auth/email/send-code | email | 204, Body 없음 |
| POST /api/v1/auth/email/verify-code | email, verificationCode(6자리) | 204 |
| POST /api/v1/auth/signup | email, password | 201 UserProfileResponse |
| POST /api/v1/auth/login | email, password | 200 accessToken/refreshToken/tokenType(Bearer) |
| POST /api/v1/auth/reissue | refreshToken | 200 새 accessToken/refreshToken/tokenType |
| POST /api/v1/auth/logout | refreshToken | 204, 해당 Refresh Token 삭제 |

시제품 업데이트에서는 `POST /api/v1/auth/login`에 선택 필드 `rememberSession`을 추가한다.
값을 생략하면 기존 갱신 토큰 만료가 적용된다. `true`이면 첫 로그인부터 최대 7일이며 재발급으로 마감이 연장되지 않는다.
Android는 자동 로그인을 선택했을 때만 갱신 토큰을 Android Keystore로 암호화해 기기에 저장한다.
로그아웃, 비밀번호 변경, 계정 탈퇴는 저장된 자동 로그인 정보를 지운다.
이미 가입된 이메일은 대소문자와 관계없이 가입용 코드 발송·확인·최종 가입 단계에서 `409 USER_ALREADY_EXISTS`를 반환한다. 이 응답의 발송 요청은 메일을 보내지 않는다.
V3.2의 새 가입 비밀번호는 6~72자의 공백 없는 ASCII이며 영문 대문자·숫자·특수문자를 각각 하나 이상 포함해야 한다. 위반하면 기존 오류 규격인 `400 VALIDATION_ERROR`를 반환한다. 기존 비밀번호 해시와 로그인·비밀번호 변경 규칙은 그대로 적용된다.

### 신체 변화 기록

모든 경로의 공통 접두사는 `/api/v1/users/me/body-measurements`다. 로그인한 사용자 ID는 인증에서 가져온다. `date`는 ISO 날짜이며 `weightKg`, `muscleKg`, `bodyFatPercent` 중 하나 이상을 입력한다. 입력하지 않은 값은 null이다. 몸무게·근육량은 0 초과~1000 kg, 체지방률은 0~100%다.

| 메서드·경로 | 동작 |
| --- | --- |
| GET | 본인 기록을 날짜 오름차순으로 조회한다. |
| POST | 날짜별 기록을 추가한다. 같은 날짜가 있으면 409를 반환한다. |
| PUT `/{date}` | 기존 날짜의 기록을 수정한다. 요청의 날짜를 바꿀 수 있으며, 기존 기록이 없으면 404, 이동할 날짜가 이미 있으면 409다. |
| DELETE `/{date}` | 그날의 본인 기록을 지우고 204를 반환한다. 이미 지워진 날도 204다. |
| POST `/import` | `{"records":[...]}`를 최대 200건까지 한 번에 받는다. 서버에 없는 날짜만 저장하고 204를 반환한다. |

Flyway V6가 기존 PostgreSQL에 새 테이블을 생성한다. 계정과 날짜의 조합은 유일하며, 탈퇴 때 해당 계정의 신체 변화 기록을 삭제한다. 프로필의 키·체중, 운동 기록, AI 피드백에 사용하는 측정값 계약은 기존 경로를 따른다.

AuthController의 경로는 SecurityConfig에서 공개되지만 재발급/로그아웃은 body Refresh Token 검증을 한다.
가입·로그인은 이메일/비밀번호를 사용하며, 개발 이메일 코드는 실제 발송 대신 로그로 제공한다.
현재 Backend Access Token 15분 / Refresh Token 30분, Rotation은 조건부 삭제로 단일 성공을 제한한다.
Android는 공유 InMemoryAuthSession을 사용하며 자동 reissue·디스크 인증 복원은 없다.
비밀번호 강도·로그아웃·만료의 장기 제품 정책은 기존 승인 상태와 별개로 검토한다.

## User

§12~13의 현재 필드를 따른다. GET/PATCH /users/me → 200 UserProfileResponse,
PATCH /users/me/password → currentPassword/newPassword 요청·204,
DELETE /users/me → Body 없음·204다. 모두 Bearer 인증이 필요하다.
프로필 응답은 id/email/role/createdAt/updatedAt/status/provider와 nullable nickname/gender/height/weight/birthDate다.
프로필 PATCH에서 null/생략은 유지이며 삭제 기능이 아니다.
비밀번호 변경·탈퇴는 Refresh Token 전체 삭제; 탈퇴는 WITHDRAWN 상태 전환이며 물리 삭제가 아니다.
발급된 Access Token의 전 API 즉시 무효화를 이 응답만으로 보장하지 않는다.

## ExerciseRecord

모든 기록 API는 Bearer 인증과 owner 검사를 수행한다.

- POST /api/v1/exercise-records: exerciseType, startedAt, endedAt, durationMs 필수;
  반복 운동 repetitionCount / PLANK holdDurationMs 중 해당 값만 사용한다. score와 feedbackCodes는 nullable이다.
- 서버는 endedAt >= startedAt, 비음수 실적/경과, 운동별 rep/hold 배타 조건을 검증한다.
  score 범위/공식, 세트·목표·종료 사유 필드는 현재 정의하지 않는다.
- X-Candidate-Id는 owner 범위 `[A-Za-z0-9._:-]{1,128}`이다. 같은 키+같은 payload는 같은 기록을 반환한다.
  다르면 409 EXERCISE_RECORD_IDEMPOTENCY_CONFLICT. 사용자 쓰기 lock과 owner/candidate unique 제약이 있다.
- header가 없으면 서버가 UUID를 생성하므로 재전송의 동일성을 보장하지 않는다. Android는 저장 후보의 안정된 키를 전송한다.
- 성공은 201과 Location, ExerciseRecordResponse 전체다. recordId는 JSON Number(Long).
- GET 목록은 page>=0, 기본 page=0/size=20, size=1~100; startedAt DESC 다음 id DESC.
  응답은 content, page, size, totalElements, totalPages.
- GET /api/v1/exercise-records/{recordId}: 자기 기록 200, 없거나 다른 소유자면 404.
- Response 필드: recordId/exerciseType/startedAt/endedAt/durationMs/repetitionCount/holdDurationMs/score/feedbackCodes/createdAt.
  없는 세트/목표/정상 비율/종료 상태를 Android에서 임의 생성하지 않는다.
- 날짜 필터/월간 통계/세트 저장/루틴 기록 API는 없다. Android 달력은 전체 페이지를 읽고 로컬 시간대로 표시하는 별도 클라이언트 집계다.
- 오류 공통 body는 code/message/timestamp이며 상세 상태는 Controller/Service/ErrorCode를 확인한다.

중도 저장의 결과 불명확 확인·최종 미저장 보장·409 복구 UX는 아직 별도 계약이 필요하다.
현재 Live SAVE_AND_EXIT는 비활성이다. 일반 timeout/5xx를 확정 미저장이나 저장 성공으로 표시하지 않는다.

# 45. 루틴 API 요구 — PROPOSED / TBD, 구현 PLANNED

제품 정책은 [R01~R35](routine-requirements.md) DECIDED다. Endpoint URL·DTO·ErrorCode·Enum은 아직 정하지 않는다.

| 필요한 기능 | 공동 계약 검토 데이터/규칙 | 관련 정책 |
|---|---|---|
| 기본/개인 루틴 CRUD·복사 | 계정 소유권, 중복 종목 항목/순서, 편집 버전, 삭제 제약 | R01~R02/R06/R08~R09/R16~R18 |
| 실행 생성·상태 조회·진행 저장 | 실행 스냅샷, 항목별 상태/목표/실적, 세트 체크포인트, 미시작 기록 미생성 | R03~R05/R10/R15/R19/R35 |
| 일시 중단·이어 실행 | 서버 확정 상태, 부분 실적 안내, 실행 권한, 중단 시간 제외 | R11~R14/R25/R30~R33 |
| 재시도·중복 방지·오프라인 | 계정별 보관, 안정 요청 키/payload 충돌, 최종 결과 확인, 원자성 | R20~R21/R24/R27~R29 |
| 기기 전환·강제 복구 | 단일 활성 실행, 권한 세대/동등한 오래된 요청 차단, 마지막 확정 상태 | R13~R14/R22~R26 |
| 루틴/개별 기록·비율 | 실행과 개별 기록 연결, 부분/건너뜀 보존, 진행률/달성률 구분 | R04~R05/R15/R17/R34~R35 |

권한 세대 등은 검토 개념이며 DTO 필드로 확정하지 않는다. 기존 candidate header는 현재 단일 운동 저장 계약이며
루틴 전체/세트 재시도 프로토콜을 대체하지 않는다. 점수·통계·AI Coach·결제의 신규 계약도 공동 검토(TBD)다.

# 46. 자세 측정 저장·평가 조회 — 2026-11-13 백엔드 구현 계약

이 절은 `feature/postgresql-team-migrations`의 백엔드 구현·검증 결과를 기록한 문서 보완이며, 해당 구현이 main에 포함되었음을 뜻하지 않는다. 사용자 후속 지시로 기존 후보를 백엔드 구현 기준으로 채택했다. Android 구현 완료나 `pilot-1`의 운영 채점 승인을 의미하지 않는다. 아래 확장은 §44 기존 기록 필드/score/후보 키 계약을 보존한다.

- POST `/api/v1/exercise-records`에 선택 객체 `poseMeasurements` 추가. 생략/null은 기존 동작이다. 객체가 있으면 기존 검토 구현 `sessionDetails`의 세트/목표/종료 사유가 필요하다. 유효하지 않은 객체·유형·각도·번호·실적 불일치는 400 `VALIDATION_ERROR`.
- `sessionDetails.timing`은 시제품의 선택 필드다. 값이 있으면 `elapsedMs`는 기존 `durationMs`와 같으며 `0 ≤ activeMs ≤ activeWithRestMs ≤ elapsedMs`를 만족해야 한다. 세 값은 기기의 단조 시계로 계산한다. 전체 경과는 운동 화면을 시작한 뒤 마칠 때까지, 실제 운동은 측정 중인 구간, 운동과 휴식은 측정 구간과 세트 사이 휴식 구간의 합이다. 이전 기록은 이 값 없이 읽을 수 있다.
- 세트 사이에 종료한 시제품 기록은 기존 `PARTIAL_RECORD_SAVED`를 사용한다. `goal`에는 처음 목표를, `sets`에는 완료한 세트만 저장한다.
- 정상 완료+측정 객체의 기록 저장과 평가 작업 접수는 같은 트랜잭션. 기록별 평가 작업 PK로 한 건만 존재한다. 같은 `X-Candidate-Id`/본문은 같은 recordId, 측정만 다른 본문도 기존 409 충돌이다. 기존 POST 성공 응답 필드는 유지하며 서버 자세 점수를 기존 score에 덮어쓰지 않는다.
- GET `/api/v1/exercise-records/{recordId}/pose-evaluation`: Bearer/ACTIVE/소유자 검사. 타인/없는 기록은 기존 404, 잘못된 번호는 400. 200의 필드는 recordId/evaluationStatus/rubricVersion/approval/score/sets/aiStatus/promptVersion/summary/feedback.
- V3.5의 `includeAnalysis=true`는 세트별 `repetitionScores`에 평가된 회차 번호와 점수를 담는다. 각 항목에는 점수와 참고 각도 범위가 포함된다. 측정이 부족한 회차는 목록에 없다. 기존 클라이언트는 추가 필드를 무시할 수 있다.
- V3.6은 기록 저장 요청에 선택적으로 `poseViewMeasurements`를 보낸다. `schemaVersion: 2`에서 반복 운동은 회차마다, 유지 운동은 세트마다 `cameraView`가 있다. 측면은 기존 관절 각도, 정면 스쿼트는 무릎 안쪽 움직임과 좌우 차이만 담는다. 반측면·방향 미확인·유지 중 시점 변경은 자세 점수에서 제외한다. 분석 응답의 `viewScores`는 방향별 평가 수와 참고 점수, 세트의 `cameraViews` 또는 `cameraView`는 측정 방향을 설명한다. 서로 다른 기준의 점수는 나누어 표시한다.
- 평가 상태: QUEUED/RUNNING/READY/INSUFFICIENT_MEASUREMENTS/NOT_APPLICABLE/AWAITING_RULE_APPROVAL/FAILED/CANCELLED. 측정 없음·중간 종료는 NOT_APPLICABLE이며 평가 행을 만들지 않는다. 연결된 측정이 있는 과거 정상 완료 기록은 최초 GET에서 접수한다.
- `pilot-1`은 검증 전용, approval=UNAPPROVED_PILOT. `pose.evaluation.pilot-enabled` 기본 false. 검증 true 환경에서만 파일럿 점수를 계산한다. 점수 부족은 null이다. 실사용자용 운영 외부 AI provider는 없으며, 지정 합성 계정·고정 fixture에 제한된 로컬 실호출 provider로 검증했다.
- `sets`는 인정/평가 반복 수 또는 인정 유지 시간과 관측 evidence를 포함한다. feedback은 kind/evidenceIds/message이며 한국어 사실/개선 조언은 검증된 관측을 기준으로 조립한다.
- AI 재요청 POST 후보, 외부 동의·철회 API와 실사용자 대상 운영 외부 호출은 아직 제공하지 않는다.

전체 요청 fixture, 응답 예시, 상태/폴링 및 네 운동 매핑: [백엔드 인계 계약](https://github.com/IK-DWI/S-care/blob/ecb08946a6f5c23ad8603cd69e8429b61151694e/backend/docs/pose-feedback-handoff.md).

## 자세 평가 AI+ 연결 갱신 — pose-ko-2

POST/GET·소유권·후보 키 계약은 유지한다. promptVersion은 `pose-ko-2`이며, feedback[].message는 서버 관측 사실 + **방향/부위/제한 문법을 검증한 AI 행동 조언 원문**이다. 서버 고정 조언만으로 AI 성공을 반환하지 않는다. aiStatus에 CONFIGURATION_ERROR(로컬 활성화 설정 누락)와 SYNTHETIC_SCOPE_DENIED(지정 합성 범위 불일치)를 추가한다. 둘 다 점수/기록을 유지하는 terminal 상태다.

기본 모드는 외부 전송 비활성. `postgresql,aiplus-synthetic` + `POSE_AI_MODE=synthetic-live` + 전용 5433/loopback + 서버 key/model/지정 합성 계정 + 고정 전체 fixture 일치에서만 로컬 실호출 provider를 선택한다. 실제 사용자 외부 전송은 영속 동의·철회·삭제가 미구현이라 활성화하지 않는다. 실행법·Swagger: [로컬 합성 실검증](https://github.com/IK-DWI/S-care/blob/ecb08946a6f5c23ad8603cd69e8429b61151694e/backend/docs/aiplus-synthetic-live.md). 해당 실행 문서의 key/model 미주입·실호출 미실행 설명은 준비 단계 이력이며, 최신 결과는 아래 검증 기록을 따른다.

2026-11-13 23:07 KST, 합성 운동 데이터로 티그리스 AI+ 백엔드 실호출 검증을 완료했다. 사용자가 확인한 서버 로그는 **HTTP 200**, `model=gpt-6-astra`, `prompt=pose-ko-2`, `state=READY`이며, 검증 스크립트는 **`aiStatus=READY`**, **`sameRecordId=true`**를 반환했다. 합성 데이터 실호출 성공과 READY 결과의 동일 `recordId` 조회를 확인했다. 근거: [검증 기록의 AI+ 합성 데이터 실호출 검증](https://github.com/IK-DWI/S-care/blob/ecb08946a6f5c23ad8603cd69e8429b61151694e/backend/docs/pose-feedback-verification.md#ai-합성-데이터-실호출-검증--2026-11-13-2307-kst). 이번 문서 보완에서는 실호출·검증 스크립트를 재실행하지 않았다.

Android 실기기의 측정·DTO 전송·결과 표시를 포함한 서버 연동 검증은 아직이며 다음 검증 단계다. 실사용자 외부 전송을 위한 영속 동의·철회·삭제와 운영 채점 기준 승인은 후속 범위로 유지한다. 합성 실호출 성공이 해당 검증·승인을 의미하지 않는다.


## Google 로그인

- `POST /api/v1/auth/google`는 Google `idToken`을 받아 검증하고 기존 S-care 토큰 응답을 반환한다. Google 서명, 발급자, 대상, 유효기간 및 확인된 이메일을 검사한다. 회원 식별 기준은 Google `sub`다.
- 같은 이메일의 기존 계정은 `409 GOOGLE_LINK_REQUIRED`를 반환한다. Gmail 또는 Workspace 주소가 처음 등록될 때는 새 S-care 계정을 만든다.
- `POST /api/v1/users/me/google`는 기존 S-care 인증과 같은 이메일의 검증된 Google `idToken`을 요구한다. 성공 시 같은 사용자 ID의 프로필을 200으로 반환한다. 반복 연결은 같은 주체에 한해 성공하고 불일치에는 `409 GOOGLE_LINK_CONFLICT`를 반환한다.
- 비밀번호가 등록된 기존 계정은 연결 이후에도 비밀번호 로그인·복구를 이용한다. 기존 사용자 테이블의 종류와 외부 식별자 열을 사용한다.
- 배포 시 동일한 Google **웹 애플리케이션 OAuth 클라이언트 ID**를 Android 빌드와 백엔드의 `SCARE_GOOGLE_CLIENT_ID`에 주입한다. 같은 Cloud 프로젝트에 패키지 `com.scare.app`과 배포 서명의 SHA-1로 등록한 Android OAuth 클라이언트도 필요하다. ID가 비어 있으면 로그인 버튼을 표시하지 않고 서버는 Google 요청에 503을 반환한다.


## 식사 기록

- `GET /api/v1/users/me/meal-diary`는 로그인한 회원의 `{revision, diary}`를 반환한다. 식단 목표, 제외 식재료, 섭취 기록과 섭취 기록을 완료한 날짜가 포함된다. 초기 버전은 0이다.
- `PUT /api/v1/users/me/meal-diary`에 조회한 `revision`과 수정한 `diary`를 보낸다. 이미 저장된 것과 동일한 내용은 현재 버전을 반환한다. 다른 기기가 먼저 수정한 내용과 충돌하면 `409 MEAL_DIARY_CHANGED`를 반환한다.
- `POST /api/v1/users/me/meal-diary/import`는 기존 앱의 로컬 데이터를 `importId`와 함께 전송한다. 같은 가져오기 ID는 한 번만 적용하고 기존 서버 항목은 UUID 기준으로 유지한다. 같은 날짜에 새 식사가 합쳐지면 하루 완료 상태를 다시 확인한다.

### 프로필 사진

- `GET /api/v1/users/me/profile-photo`는 로그인한 계정의 사진을 `200 {"imageBase64":"..."}`로 반환한다. 사진이 없으면 `204`다. 응답은 캐시하지 않는다.
- `PUT /api/v1/users/me/profile-photo`에 `{"imageBase64":"..."}`를 보내면 사진을 새로 저장하거나 교체한다. JPEG의 긴 변은 최대 512px, 디코딩한 파일은 최대 512KiB다. 성공은 `204`, 지원하지 않는 형식 또는 크기는 `400`, 용량 초과는 `413`이다. Android의 사진 선택 원본은 최대 15MB다.
- `DELETE /api/v1/users/me/profile-photo`는 사진을 지우고 `204`를 반환한다. 회원 탈퇴 시에도 사진을 삭제한다. 세 경로 모두 Bearer 인증을 사용한다.
- `day`와 `completeDays`는 1970-01-01을 0으로 한 로컬 날짜 숫자다. 식사 UUID와 계정은 별개이며 서버는 인증 정보에서 계정을 결정한다. 회원 탈퇴 시 서버의 식사 기록을 삭제한다.
