# Auth & User 구현 작업 보고서

> 과거 작업/회의 기록: 아래 구현 범위·테스트 수·미결정 목록은 원문 작성/갱신 당시의 기록이다.
> 최신 코드 기준 상태와 미해소 항목은 [현재 구현 현황](current-implementation-status.md), 후속 순서는 [로드맵](development-roadmap.md)을 확인한다.
> 원문의 내용과 결과는 보존하며 현재 검증 결과로 재사용하지 않는다.

- 작성일: 2026-10-05 (Asia/Seoul)
- 작업 브랜치: `feature/auth-user-system`
- Backend Base Package: `com.scare.backend`
- 기준: 현재 소스 코드와 마지막 빌드·테스트 결과
- 관련 계약: [API Contract](api-contract.md)

## 1. 구현 개요

이메일 인증 → 회원가입 → 로그인 → 사용자 조회 → 토큰 재발급 → 로그아웃 흐름을 구현했다. 실시간 자세 분석과 영상 처리는 Android에서 수행하며, 이번 작업은 사용자와 인증 기능에 한정한다.

| 기술 | 적용 내용 |
|---|---|
| Java 21 / Spring Boot 4.1.1 | Backend 실행 및 REST API |
| Spring Security | Stateless 인증, 경로별 접근 제어, BCrypt 빈 |
| JJWT 0.13.0 | HS256 서명, Access/Refresh Token 발급·검증 |
| BCrypt | 가입 시 비밀번호 해싱, 로그인 시 검증 |
| Spring Data JPA | User, RefreshToken, EmailVerification 저장·조회 |
| H2 | 로컬 메모리 DB `jdbc:h2:mem:testdb` |
| Jakarta Validation | 필수 입력, 이메일 형식, 인증코드 형식 검증 |
| springdoc-openapi 3.1.1 | Swagger UI 및 OpenAPI JSON, JWT Authorize |

DTO와 JPA Entity를 분리했고, `@RestControllerAdvice`로 표준 에러 응답을 제공한다. Security에서 발생하는 인증·권한 오류도 같은 에러 형식으로 연결했다.

## 2. 주요 생성·수정 파일

아래 경로는 `backend/`를 기준으로 한다. Java 파일의 공통 경로는 `src/main/java/com/scare/backend/`이다.

| 구분 | 파일 | 책임 |
|---|---|---|
| Entity / Enum | `domain/user/UserEntity.java`, `Role.java` | 사용자, 이메일 중복 제약, 역할, 이메일 인증 상태, 생성 시각 |
| Entity | `domain/user/RefreshTokenEntity.java` | 사용자 ID, 토큰 문자열, 만료 시각; 토큰 저장 길이 512 |
| Entity | `domain/user/EmailVerificationEntity.java` | 이메일, 6자리 코드, 만료 시각, 검증 상태 |
| Repository | `domain/user/UserRepository.java` | 사용자 저장·조회, 이메일 중복 확인 |
| Repository | `domain/user/RefreshTokenRepository.java` | 토큰 조회 및 Rotation용 원자적 조건부 삭제 |
| Repository | `domain/user/EmailVerificationRepository.java` | 이메일별 최신 인증 기록 조회 |
| 요청 DTO | `domain/auth/dto/EmailSendCodeRequest.java`, `EmailVerifyCodeRequest.java` | 이메일 인증 요청 |
| 요청 DTO | `domain/auth/dto/SignupRequest.java`, `LoginRequest.java` | 가입·로그인 요청 |
| 요청 DTO | `domain/auth/dto/RefreshTokenRequest.java` | 재발급·로그아웃 요청 |
| 응답 DTO | `domain/auth/dto/TokenResponse.java` | Access Token, Refresh Token, Bearer 유형 |
| 응답 DTO | `domain/user/dto/UserProfileResponse.java` | ID, 이메일, Role, 생성 시각; 비밀번호 제외 |
| Service | `domain/auth/AuthService.java` | 인증·가입·로그인·Rotation·로그아웃·현재 사용자 조회 |
| Controller | `domain/auth/AuthController.java` | 인증 API |
| Controller | `domain/user/UserController.java` | 현재 사용자 조회 API |
| Security | `global/security/SecurityConfig.java` | BCrypt, Stateless, CSRF 비활성화, 공개·보호 경로, Filter 순서 |
| JWT | `global/security/JwtTokenProvider.java` | HS256 발급, 서명·만료·토큰 유형 검증 |
| Filter / Principal | `global/security/JwtAuthenticationFilter.java`, `JwtPrincipal.java` | Bearer 추출, 인증 객체와 권한 등록 |
| 에러 | `global/error/ApiException.java`, `ErrorResponse.java`, `GlobalExceptionHandler.java` | 상태 코드 및 표준 에러 응답 |
| Swagger | `global/config/SwaggerConfig.java` | `S-care API 명세서`, JWT Bearer Scheme, 공개 인증 API 표시 |
| 빌드 | `build.gradle.kts` | JJWT·springdoc 추가; 기존 Security·Validation 유지 |
| 환경 | `src/main/resources/application.properties` | H2 설정 및 JWT Secret 환경 변수 연결 |

## 3. API 엔드포인트 요약

요청과 응답은 JSON이며, 필드는 camelCase를 사용한다. 시각은 ISO-8601 UTC, 사용자 `id`는 JSON 숫자이다.

| 기능 | Method | Endpoint | 요청 Body | 성공 응답 | Access Token |
|---|---|---|---|---|---|
| 인증코드 발급 | POST | `/api/v1/auth/email/send-code` | `email` | 204, Body 없음 | 불필요 |
| 인증코드 확인 | POST | `/api/v1/auth/email/verify-code` | `email`, `verificationCode` | 204, Body 없음 | 불필요 |
| 회원가입 | POST | `/api/v1/auth/signup` | `email`, `password` | 201, UserProfileResponse | 불필요 |
| 로그인 | POST | `/api/v1/auth/login` | `email`, `password` | 200, TokenResponse | 불필요 |
| 토큰 재발급 | POST | `/api/v1/auth/reissue` | `refreshToken` | 200, TokenResponse | 불필요; Refresh Token 필요 |
| 로그아웃 | POST | `/api/v1/auth/logout` | `refreshToken` | 204, Body 없음 | 불필요; Refresh Token 필요 |
| 내 정보 조회 | GET | `/api/v1/users/me` | 없음 | 200, UserProfileResponse | 필요 |

### 이메일 인증 요청

`send-code`:

```json
{
  "email": "tester@example.com"
}
```

`verify-code` — 인증코드는 앞자리 0을 유지할 수 있도록 문자열로 전송한다:

```json
{
  "email": "tester@example.com",
  "verificationCode": "012345"
}
```

### 가입·로그인 요청

```json
{
  "email": "tester@example.com",
  "password": "test-password"
}
```

### 로그인·재발급 응답

```json
{
  "accessToken": "<access-token>",
  "refreshToken": "<refresh-token>",
  "tokenType": "Bearer"
}
```

### 재발급·로그아웃 요청

```json
{
  "refreshToken": "<current-refresh-token>"
}
```

### 가입·내 정보 응답 예시

```json
{
  "id": 1,
  "email": "tester@example.com",
  "role": "ROLE_USER",
  "createdAt": "2026-10-05T11:00:00Z"
}
```

### 인증 헤더

```http
Authorization: Bearer <access-token>
```

`/users/me`는 SecurityContext의 사용자 ID로 DB를 조회한다. 요청 Body나 별도 `userId` 파라미터로 조회 대상을 정하지 않는다.

## 4. 보안 및 비즈니스 정책

| 항목 | 현재 구현 |
|---|---|
| Access Token | HS256, 발급 후 15분; `userId`, `email`, `role`, `tokenType=ACCESS`, `sub`, `iat`, `exp` 포함 |
| Refresh Token | HS256, 발급 후 30분; `userId`, `tokenType=REFRESH`, `sub`, `jti`, `iat`, `exp` 포함 |
| Refresh 저장 | 토큰 문자열과 사용자 ID, JWT의 만료 시각을 DB에 저장 |
| Rotation | 서명·유형·JWT/DB 만료·DB 토큰 일치·사용자 ID를 검증하고 기존 토큰 삭제 후 새 토큰 쌍 발급 |
| 동시 Rotation | 조건부 DELETE 결과가 1인 요청만 성공; 이미 삭제된 토큰의 재사용은 401 |
| 로그아웃 | 전달한 Refresh Token을 삭제; 다른 로그인에서 발급한 Refresh Token은 유지 |
| Access 폐기 | 로그아웃·재발급으로 즉시 폐기되지 않으며 기존 만료까지 유효 |
| 이메일 코드 | `SecureRandom`으로 생성한 6자리 숫자 문자열, 5분 유효 |
| 코드 전달 | 실제 메일 발송 없이 개발 콘솔의 `log.info`로 출력 |
| 재발송 | 가장 최근 생성된 인증 기록을 사용; 이전 코드로 가입 인증을 대체할 수 없음 |
| 회원가입 | 이메일 중복 검사, 최신 인증 기록의 검증 상태·만료 확인, BCrypt 저장, User의 `emailVerified=true` 설정 |
| 인증 기록 소비 | 가입 성공 시 사용한 인증 기록 삭제 |
| 비밀번호 입력 | 필수·공백 금지; BCrypt 입력 제한에 따라 UTF-8 72바이트 이하; 추가 강도 정책은 미구현 |
| RBAC 기반 | `ROLE_USER`, `ROLE_ADMIN`을 정의하고 JWT의 Role을 Spring Security GrantedAuthority에 등록 |
| 기본 역할 | 회원가입 사용자는 `ROLE_USER`; 관리자 승격 API와 Role별 전용 접근 제한은 미구현 |
| 세션 / CSRF | `SessionCreationPolicy.STATELESS`, CSRF 비활성화 |
| 토큰 유형 분리 | Refresh Token은 API Bearer 인증용 Access Token으로 사용할 수 없음 |

### 공개·보호 경로

| 접근 정책 | 경로 |
|---|---|
| 공개 | `/api/v1/auth/**`, `/h2-console/**` |
| 공개 | `/swagger-ui/**`, `/swagger-ui.html`, `/v3/api-docs/**` |
| 인증 필요 | 그 외 `/api/v1/**` |
| 접근 거부 | 위 규칙에 포함되지 않는 나머지 경로 |

### JWT Secret 및 DB 실행 환경

- `JWT_SECRET` 환경 변수로 256비트 이상의 Base64 키를 주입할 수 있다. 실제 키 값은 이 보고서에 포함하지 않는다.
- 현재 `application.properties`에는 고정된 개발용 기본 키가 설정되어 있다. Provider는 빈 설정값을 받으면 실행 시 무작위 키를 생성하지만, 현재 기본 설정에서는 고정 키가 사용된다.
- H2 메모리 DB의 사용자·인증 기록·Refresh Token은 앱을 완전히 종료하면 사라진다. 재시작 전 토큰으로 검증할 때 이 차이를 고려해야 한다.
- `/h2-console/**` 접근 허용은 콘솔 기능의 활성화와 별개이다. 현재 설정에는 콘솔 활성화 속성이 없다.

## 5. 표준 에러 응답

Android는 `message` 대신 HTTP 상태와 안정적인 `code`로 오류를 분기한다.

```json
{
  "code": "AUTH_INVALID_CREDENTIALS",
  "message": "Email or password is invalid.",
  "timestamp": "2026-10-05T11:00:00Z"
}
```

| HTTP 상태 | code | 발생 조건 |
|---|---|---|
| 400 | `VALIDATION_ERROR` | 필수 입력 누락, 이메일·코드 형식 오류, 잘못된 JSON, 가입 비밀번호 72바이트 초과 |
| 400 | `EMAIL_NOT_VERIFIED` | 인증 기록 없음 또는 미검증 이메일로 가입 시도 |
| 400 | `EMAIL_INVALID_CODE` | 최신 인증코드 불일치 |
| 400 | `EMAIL_CODE_EXPIRED` | 코드 만료; 검증 완료 후라도 가입 시점에 만료되면 발생 |
| 401 | `AUTH_INVALID_CREDENTIALS` | 로그인 이메일·비밀번호 불일치 또는 내 정보 조회 대상 사용자 없음 |
| 401 | `AUTH_REQUIRED` | 보호 API에 인증 정보 없이 접근 |
| 401 | `AUTH_TOKEN_EXPIRED` | JWT 만료 또는 재발급 시 DB 토큰 만료 |
| 401 | `AUTH_INVALID_TOKEN` | 위조·손상·잘못된 유형·DB 불일치·폐기된 토큰 |
| 403 | `EMAIL_NOT_VERIFIED` | 미인증 사용자 로그인 |
| 403 | `AUTH_FORBIDDEN` | 접근이 허용되지 않는 경로 |
| 409 | `USER_ALREADY_EXISTS` | 가입 이메일 중복 |
| 409 | `RESOURCE_CONFLICT` | 기타 DB 무결성 충돌 |
| 500 | `INTERNAL_SERVER_ERROR` | 예상하지 못한 서버 오류 |

서명과 만료가 유효하지만 DB에서 이미 삭제된 Refresh Token으로 로그아웃하면 204를 반환한다. 만료되거나 위조된 Refresh Token으로 로그아웃하면 401을 반환한다.

## 6. Swagger 테스트 절차

### 실행

`backend/` 디렉터리에서 실행한다. Java 21이 필요하며 현재 기본 DB는 H2이므로 MySQL 실행은 필요하지 않다.

```bash
./gradlew bootRun
```

기본 포트로 실행한 경우 다음 주소를 연다:

```text
Swagger UI: http://localhost:8080/swagger-ui/index.html
진입 경로:  http://localhost:8080/swagger-ui.html
OpenAPI:    http://localhost:8080/v3/api-docs
```

### 정상 흐름

1. Swagger의 `POST /api/v1/auth/email/send-code`에서 **Try it out**으로 이메일을 전송한다. 204를 확인한다.
2. 실행 터미널에서 `Email verification code for <email>: <code>` 로그를 확인한다.
3. 발급 후 5분 이내에 `POST /api/v1/auth/email/verify-code`로 같은 이메일과 코드를 전송한다. 204를 확인한다.
4. 코드 만료 전 `POST /api/v1/auth/signup`을 호출한다. 201과 사용자 프로필을 확인한다.
5. `POST /api/v1/auth/login`을 호출해 Access Token과 Refresh Token을 받는다.
6. 상단 **Authorize**의 `bearerAuth`에 **Access Token 문자열만** 입력한다. `Bearer ` 접두사는 Swagger가 추가한다.
7. `GET /api/v1/users/me`를 호출하고 현재 사용자의 프로필과 200을 확인한다.
8. `POST /api/v1/auth/reissue`의 Body에 현재 Refresh Token을 입력한다. 새 토큰 쌍을 받으면 두 토큰을 모두 교체하고 Swagger Authorize 값도 갱신한다.
9. 이전 Refresh Token으로 재발급을 시도해 `401 / AUTH_INVALID_TOKEN`을 확인한다.
10. 새 Refresh Token으로 `POST /api/v1/auth/logout`을 호출해 204를 확인한다. 같은 토큰으로 재발급하면 401이어야 한다.

공개 인증 API는 Swagger에서도 인증을 요구하지 않는다. 로그아웃 후에도 Swagger에 남은 Access Token은 만료 전까지 `/users/me` 호출에 사용할 수 있다. 클라이언트 로그아웃 시에는 저장한 두 토큰과 Swagger Authorize 값을 함께 지운다.

### 오류 흐름

| 테스트 | 기대 결과 |
|---|---|
| 인증 없이 가입 | 400, `EMAIL_NOT_VERIFIED` |
| 틀린 6자리 코드 | 400, `EMAIL_INVALID_CODE` |
| 5분 경과 후 코드 확인·가입 | 400, `EMAIL_CODE_EXPIRED` |
| 같은 이메일로 재가입 | 409, `USER_ALREADY_EXISTS` |
| 잘못된 비밀번호로 로그인 | 401, `AUTH_INVALID_CREDENTIALS` |
| Authorize 해제 후 `/users/me` | 401, `AUTH_REQUIRED` |
| 손상된 Access Token으로 `/users/me` | 401, `AUTH_INVALID_TOKEN` |
| Refresh Token을 Authorize에 입력 | 401, `AUTH_INVALID_TOKEN` |
| 폐기한 Refresh Token으로 재발급 | 401, `AUTH_INVALID_TOKEN` |

## 7. Android 연동 체크 포인트

- 가입과 로그인은 동일한 이메일 문자열을 사용한다. 현재 Backend는 이메일의 대소문자 변경이나 trim 등 정규화를 수행하지 않는다.
- 인증코드 화면에서 앞자리 0을 유지하고 숫자 문자열 6자리로 전송한다. 가입까지 코드의 최초 발급 후 5분 안에 완료한다.
- 일반 API에는 Access Token만 Bearer 헤더로 전송한다. Refresh Token은 재발급·로그아웃의 JSON Body로 전송한다.
- Rotation 성공 시 기존 Refresh Token은 폐기되므로 새 토큰 쌍을 함께 저장한다. 여러 401 응답이 동시에 발생해도 재발급 요청은 한 번만 수행하도록 직렬화한다.
- 재발급에도 실패하면 로그인 화면으로 돌아간다. 오래된 Refresh Token으로 재발급을 반복하지 않는다.
- 204 응답은 Body가 없으므로 JSON 역직렬화를 시도하지 않는다. 가입은 201, 로그인·재발급·사용자 조회는 200을 처리한다.
- 프로필 필드는 `id`, `email`, `role`, `createdAt`이다. `id`는 `Long`, `createdAt`은 UTC 시각으로 처리한다.
- Android Emulator의 로컬 Backend 접속 주소는 일반적으로 `http://10.0.2.2:8080`이다. 실제 기기에서는 PC의 접근 가능한 주소를 사용하며, 개발 환경 HTTP 허용 설정은 Android 담당자가 확인한다.
- 토큰·비밀번호·Authorization 헤더를 클라이언트 로그에 기록하지 않는다.

## 8. 검증 결과

아래는 코드 구현 당시 실제 실행한 마지막 결과이다. 보고서 작성 과정에서는 빌드·테스트를 재실행하지 않았으며, 기존 XML 결과를 확인했다.

```bash
./gradlew compileJava
./gradlew test
```

| 검증 | 결과 |
|---|---|
| Java 컴파일 | BUILD SUCCESSFUL |
| `BackendApplicationTests` | 1개 통과; Spring Context / H2 초기화 |
| `JwtTokenProviderTests` | 6개 통과; 서명·유효기간·만료·유형·키 길이 |
| `SecurityConfigTests` | 4개 통과; 공개·보호 경로, BCrypt, Swagger 접근·명세 |
| `AuthIntegrationTests` | 6개 통과; 인증 전체 흐름, 오류, 동시 Rotation |
| 합계 | 17개, 실패 0, 오류 0, 건너뜀 0 |
| 브라우저 수동 확인 / Emulator / 실제 기기 | 미실행; Swagger 절차는 위 가이드로 수행 필요 |

테스트 코드는 `backend/src/test/java/com/scare/backend/` 아래에 있으며 결과는 `backend/build/test-results/test/`에서 확인할 수 있다.

## 9. 공통 계약 및 후속 작업

- 고정 계약인 `/api/v1` Prefix, signup·login·users/me 경로, JWT Bearer, camelCase, UTC 시각, 표준 에러 응답을 적용했다.
- 기존 `api-contract.md`의 인증 DTO, Refresh Token, Rotation, Logout, 유효기간, 사용자 프로필 항목에는 TBD/PROVISIONAL 표시가 남아 있다. 이번 사용자 요구사항으로 구현한 내용과 문서 상태가 다르므로 이 보고서는 현재 동작의 공유 자료이며 공통 계약 문서를 대체하지 않는다.
- Android와 Backend가 위 Endpoint·DTO·상태 코드를 공동 검토한 뒤 `api-contract.md` 및 `decision-log.md`를 동기화해야 한다.
- 실제 이메일 발송, 인증코드 발급·검증 횟수 제한, 관리자 관리 API와 Role별 권한 제한은 아직 구현하지 않았다.
- 로그아웃 시 Access Token 즉시 폐기, 토큰 재사용 탐지 후 전체 세션 폐기, 오래된 인증·토큰 기록 정리 정책은 추가 결정이 필요하다.
- 현재 H2와 고정 개발 키를 사용하는 로컬 환경이다. 배포용 Secret 주입·영속 DB·Migration 정책은 별도 작업으로 관리한다.
