# Backend 코드 품질 리팩토링 작업 보고서

> 과거 작업/회의 기록: 아래 구현 범위·테스트 수·미결정 목록은 원문 작성/갱신 당시의 기록이다.
> 최신 코드 기준 상태와 미해소 항목은 [현재 구현 현황](current-implementation-status.md), 후속 순서는 [로드맵](development-roadmap.md)을 확인한다.
> 원문의 내용과 결과는 보존하며 현재 검증 결과로 재사용하지 않는다.

- 작성일: 2026-10-06 (Asia/Seoul)
- 리팩토링 및 최종 테스트 실행일: 2026-10-05 (Asia/Seoul)
- 작업 브랜치: `chore/auditing-and-refactoring`
- Backend Base Package: `com.scare.backend`
- 기준: 현재 소스 코드, Git 변경 내역, 마지막 빌드·테스트 결과 및 JUnit XML
- 관련 문서: [API Contract](api-contract.md), [Architecture](architecture.md), [Development Guidelines](development-guidelines.md), [Decision Log](decision-log.md)
- 문서 형식 참고: [Auth & User 구현 작업 보고서](auth-implementation-report.md)

## 1. 작업 개요

인증·회원 관리 Backend 전체 운영 코드, 설정 및 기존 테스트 42개를 검토하고, API와 비즈니스 정책을 보존하는 코드 품질 리팩토링을 수행했다. 트랜잭션 기본값과 영속성 컨텍스트의 수명을 정리하고, 오류 및 비밀번호 정책의 중복 정의를 줄였으며, 실패 경로에 대한 검증을 확장했다.

Entity 캡슐화와 DTO 변환 책임처럼 이미 적절하게 구현된 부분은 그대로 유지했다. 목표 아키텍처에만 존재하는 미구현 계층이나 새 Dependency는 추가하지 않았다.

| 구분 | 결과 |
|---|---|
| 기존 리팩토링 변경 파일 | 16개: 운영 코드·설정 9개, 테스트 6개, 기존 결과 보고서 1개 |
| 트랜잭션 | Service 기본 읽기 전용, 변경 작업의 쓰기 트랜잭션 명시 |
| 영속성 컨텍스트 | OSIV 비활성화, 인증코드 저장과 로그 출력의 실행 경계 분리 |
| 오류·검증 | ErrorCode 도입, 비밀번호 정책 상수화, 필드 오류 메시지 정리 |
| 테스트 | 기존 42개 유지, 32개 사례 추가, 최종 74개 통과 |
| 보존 항목 | 기존 패키지·클래스명·경로, 인가 규칙, API 응답 구조, DB 스키마 |

이 문서의 16개는 앞선 리팩토링 작업에서 보고한 파일 수이다. 이번에 추가한 `docs/refactoring-report.md`는 그 목록에 포함하지 않는다. 기존 `backend/REFACTORING_REPORT.md`는 삭제하거나 이동하지 않았다.

## 2. 분석 범위와 판단 근거

문서는 설계·계약의 기준으로, 소스 코드와 실행 결과는 실제 구현 상태의 기준으로 사용했다. 인증 구현 보고서는 문서 스타일을 참고했으며, 그 문서의 과거 구현 범위·테스트 수를 현재 상태로 간주하지 않았다.

| 검토 대상 | 변경 전 확인 사항 | 판단 및 대응 |
|---|---|---|
| AuthService / UserService | 클래스 기본값은 쓰기 트랜잭션, 조회 메서드는 개별적으로 읽기 전용 | 클래스 기본값을 읽기 전용으로 바꾸고 변경 메서드에 쓰기 트랜잭션 명시 |
| JPA / OSIV | OSIV 설정이 명시되어 있지 않음 | `spring.jpa.open-in-view=false` 적용 |
| 응답 생성 | UserProfileResponse 변환이 서비스 내부에서 완료됨 | OSIV 없이 응답을 생성할 수 있는 현재 구조 유지 |
| Entity | private 필드, protected 기본 생성자, 도메인 변경 메서드 사용; 무의미한 Setter 없음 | Entity 수정 없이 기존 캡슐화 보존 |
| DTO 변환 | `UserProfileResponse.from(UserEntity)`가 이미 변환 담당 | 서비스에 변환 책임을 추가하거나 별도 Mapper를 만들지 않음 |
| 외부 I/O | Service에 외부 네트워크 호출 없음; 인증코드 출력용 로그 존재 | 코드 저장 트랜잭션 종료 후 로그 출력 |
| 프로필 수정 | `flush()` 이후 감사 시각을 DTO에 반영 | 응답과 DB의 updatedAt 일치를 위해 flush 유지 |
| 회원가입 | saveAndFlush로 제약 위반을 서비스 안에서 확인 | 기존 중복 사용자 예외 처리 시점 유지 |
| 토큰 회전 | 조건부 DELETE 결과로 동시 회전의 단일 성공 보장 | Repository 쿼리와 원자성 유지 |
| 공통 오류 | 문자열 오류 코드와 기본 메시지가 여러 위치에 반복 | ErrorCode로 기본 정의 통합 |
| 입력 검증 | 필드 오류도 일괄적인 일반 메시지로 응답 | 요청된 범위에서 message만 상세화 |
| 비밀번호 | 변경 DTO 정규식과 서비스의 BCrypt 바이트 제한 존재 | 기존 적용 대상을 유지한 채 PasswordPolicy로 모음 |

기존 조회 메서드도 이미 읽기 전용이었으므로, 클래스 기본값 변경만으로 기존 조회 성능이 새롭게 향상되었다고 판단하지 않는다. 이번 변경은 기본 정책을 명확하게 하고, 향후 조회 메서드에 쓰기 트랜잭션이 암묵적으로 적용되는 것을 줄이는 효과가 있다.

## 3. 변경 파일 상세 내역 — 16개

경로는 `backend/` 기준이다. 운영 Java 파일의 공통 경로는 `src/main/java/com/scare/backend/`, 테스트 Java 파일의 공통 경로는 `src/test/java/com/scare/backend/`이다.

### 운영 코드·설정 — 9개

| 번호 | 파일 | 유형 | 상세 변경 및 목적 |
|---|---|---|---|
| 1 | `domain/auth/AuthService.java` | 수정 | 클래스 기본 읽기 전용, 쓰기 메서드 명시, sendCode의 저장·로그 경계 분리, 오류 Enum 및 비밀번호 바이트 검사 사용 |
| 2 | `domain/user/UserService.java` | 수정 | 클래스 기본 읽기 전용, 프로필·비밀번호·탈퇴 메서드에 쓰기 트랜잭션 명시, 오류·비밀번호 상수 사용; 감사 시각 반영용 flush 유지 |
| 3 | `domain/user/PasswordPolicy.java` | 신규 | 비밀번호 변경의 길이·정규식·메시지, BCrypt UTF-8 72바이트 제한을 한 위치에 정의 |
| 4 | `domain/user/dto/PasswordChangeRequest.java` | 수정 | 기존 Size·Pattern 검증 값을 PasswordPolicy 상수로 참조; 허용 문자와 길이 동일 |
| 5 | `global/error/ErrorCode.java` | 신규 | 기존 오류 코드별 기본 HTTP 상태·메시지 정의 |
| 6 | `global/error/ApiException.java` | 수정 | ErrorCode 기반 생성자 및 상태·메시지 재정의용 오버로드 추가; 기존 문자열 생성자 유지 |
| 7 | `global/error/GlobalExceptionHandler.java` | 수정 | 필드 메시지 null·공백 처리, 중복 제거·정렬·단일 문자열 조합; JSON 파싱 오류 분리, 기본 오류 Enum 사용 |
| 8 | `global/security/SecurityConfig.java` | 수정 | 예외 생성에 ErrorCode 참조 적용; 인가 경로·필터 등록·보안 정책 동일 |
| 9 | `src/main/resources/application.properties` | 수정 | `spring.jpa.open-in-view=false` 추가 |

### 테스트 — 6개

| 번호 | 파일 | 유형 | 상세 변경 및 목적 |
|---|---|---|---|
| 10 | `domain/auth/AuthIntegrationTests.java` | 수정 | 탈퇴 사용자 재발급 거부 후 토큰 보존·추가 발급 없음 확인, 공통 오류 응답 필드 수 및 JSON 오류 문구 검증 |
| 11 | `domain/user/UserIntegrationTests.java` | 수정 | 기존 20자 비밀번호의 실제 길이 명시 검증, 탈퇴 후 폐기 토큰·미인증 요청의 오류 코드 검증 보강 |
| 12 | `domain/user/PasswordPolicyTests.java` | 신규 | 비밀번호 길이·문자 종류·공백·제어 문자·비ASCII 및 UTF-8 바이트 경계값 22개 |
| 13 | `global/config/ServiceTransactionTests.java` | 신규 | 비밀번호 변경·탈퇴·토큰 회전 실패 시 롤백, 인증코드 로그 시점의 트랜잭션·영속성 컨텍스트 해제 4개 |
| 14 | `global/error/GlobalExceptionHandlerTests.java` | 신규 | 필드 메시지 정리, null·빈 메시지 fallback, 전역 오류 fallback, 예상하지 못한 예외의 내부 정보 비노출 4개 |
| 15 | `global/security/SecurityConfigTests.java` | 수정 | 만료 Access/RefreshToken의 동일한 오류 계약과 미공개 경로 차단 2개 추가, 기존 미인증·잘못된 토큰 검증 보강 |

### 기존 결과 보고서 — 1개

| 번호 | 파일 | 유형 | 상세 변경 및 목적 |
|---|---|---|---|
| 16 | `REFACTORING_REPORT.md` | 신규 | 앞선 리팩토링의 분석·변경 목록·검증 결과 기록 |

## 4. 트랜잭션 및 영속성 컨텍스트 설계

### 메서드별 트랜잭션 경계

| Service / 메서드 | 최종 설정 | 이유 |
|---|---|---|
| AuthService / getMe | 클래스의 `readOnly = true` 상속 | 사용자 조회 및 DTO 변환 |
| AuthService / verifyCode, signup | 메서드 `@Transactional` | 인증 상태 변경, 사용자 저장·인증 기록 소비 |
| AuthService / login | 메서드 `@Transactional` | 사용자 확인 후 RefreshToken을 저장하는 쓰기 작업 |
| AuthService / reissue, logout | 메서드 `@Transactional` | 기존 토큰 삭제·새 토큰 저장 또는 토큰 폐기 |
| AuthService / sendCode | `Propagation.NOT_SUPPORTED` | 단일 저장은 Repository 트랜잭션에 맡기고 로그는 저장 완료 후 실행 |
| UserService / getMe | 클래스의 `readOnly = true` 상속 | 사용자 조회 및 DTO 변환 |
| UserService / updateProfile, changePassword, withdraw | 메서드 `@Transactional` | 도메인 상태 변경 및 관련 토큰 폐기의 원자성 유지 |

### 인증코드 저장과 로그 출력

```text
AuthController
    ↓
AuthService.sendCode() — 서비스 트랜잭션 없음
    ↓
EmailVerificationRepository.save() — 저장 트랜잭션 시작·커밋·자원 해제
    ↓
인증코드 로그 출력
    ↓
204 No Content
```

현재 sendCode는 Controller에서 독립적으로 호출된다. 실제 메일 발송은 추가하지 않았고 기존 개발용 로그 출력을 유지했다. 통합 테스트에서는 로그가 출력될 때 실제 트랜잭션이 활성화되어 있지 않고 EntityManagerFactory에 연결된 영속성 컨텍스트도 없는지 확인한다.

`NOT_SUPPORTED`는 향후 상위 트랜잭션 안에서 호출되더라도 그 트랜잭션을 중단하고 별도 Repository 저장을 수행하는 설정이다. 따라서 이 메서드를 다른 작업과 하나의 롤백 단위로 묶는 새 기능을 구현할 경우 경계를 다시 검토해야 한다.

### OSIV와 flush 유지 근거

```properties
spring.jpa.open-in-view=false
```

OSIV 비활성화로 웹 응답 처리 단계까지 영속성 컨텍스트가 유지되는 것을 줄인다. 현재 Entity에는 지연 로딩 연관관계가 없고 DTO는 서비스 내부에서 생성하므로, 응답 직렬화가 열린 영속성 컨텍스트에 의존하지 않는다.

프로필 수정의 `flush()`는 감사 필드 `updatedAt`을 DTO 생성 전에 갱신하기 위해 유지했다. 회원가입의 `saveAndFlush()`와 RefreshToken 조건부 삭제도 각각 제약 위반 처리와 동시 회전 제어에 필요하다. BCrypt 연산을 별도 단계로 옮기는 변경은 수행하지 않아 기존 계정 확인·변경·토큰 폐기 경계를 보존했다.

## 5. 객체 캡슐화 및 오류·검증 책임

### Entity와 DTO

UserEntity는 `updateProfile()`, `changePassword()`, `withdraw()`, `verifyEmail()`로 상태를 변경한다. EmailVerificationEntity는 `verify()`를 제공하며, RefreshTokenEntity에는 일반 수정 Setter가 없다. BaseTimeEntity의 감사 필드도 외부 Setter 없이 관리된다.

이 구조에는 제거해야 할 무의미한 Setter가 없었다. `UserProfileResponse.from()`이 이미 Entity→DTO 변환을 담당하므로 해당 코드도 변경하지 않았다. TokenResponse는 발급한 토큰 문자열을 담는 DTO이므로 Entity 변환을 위한 팩토리를 추가하지 않았다.

### 오류 정의와 맥락별 응답 보존

ErrorCode는 기존 오류 문자열과 기본 상태·메시지를 모은다. ApiException은 기본 정의를 사용하면서 필요한 경우 기존 호출 맥락의 상태 또는 문구를 유지한다.

| 사례 | 보존한 동작 |
|---|---|
| 이메일 미인증 회원가입 | 400 / `EMAIL_NOT_VERIFIED` |
| 이메일 미인증 로그인 | 403 / `EMAIL_NOT_VERIFIED` |
| 로그인 자격 증명 불일치 | 401 / `AUTH_INVALID_CREDENTIALS`, 기존 로그인 오류 문구 |
| 사용자 조회 대상 없음 | 401 / `AUTH_INVALID_CREDENTIALS`, `User no longer exists.` |
| 탈퇴 사용자 인증·회원 API 접근 | 403 / `USER_WITHDRAWN`, 각 API의 기존 문구 |

### 필드 오류 메시지 처리

```text
FieldError.defaultMessage
    → null 제외
    → 앞뒤 공백 정리
    → 빈 문자열 제외
    → 중복 제거
    → 문자열 정렬
    → "; "로 연결
```

유효한 필드 메시지가 없으면 `Request validation failed.`를 사용한다. 필드 오류가 없는 전역 검증 오류도 같은 fallback을 사용하며, 잘못된 JSON 역시 기존 일반 문구를 유지한다. rejectedValue나 BindingResult의 문자열 표현을 응답에 붙이지 않는다.

다음은 비밀번호 변경의 형식 오류 응답 예시이다. timestamp는 예시 값이다.

```json
{
  "code": "VALIDATION_ERROR",
  "message": "비밀번호는 8~20자의 영문 대소문자, 숫자, 특수문자를 포함해야 합니다.",
  "timestamp": "2026-10-05T13:49:00Z"
}
```

### 비밀번호 정책

PasswordPolicy는 기존 정책 값을 모았으며 새로운 강도 정책을 도입하지 않았다.

| 적용 대상 | 유지한 규칙 |
|---|---|
| 비밀번호 변경의 newPassword | 8~20자, 영문 대문자·소문자·숫자·특수문자 각각 포함, 공백 없는 출력 가능한 ASCII |
| 회원가입 비밀번호 | 기존 필수·공백 검사와 BCrypt UTF-8 72바이트 한도; 변경 API의 정규식은 적용하지 않음 |
| 로그인·현재 비밀번호 확인 | 기존 BCrypt 바이트 한도와 비밀번호 일치 검증 |

## 6. 아키텍처 개선 효과

| 개선 항목 | 효과 | 근거 또는 한계 |
|---|---|---|
| 트랜잭션 기본값 | 쓰기 작업의 의도를 메서드에서 확인 가능; 새 조회 메서드의 기본값 명확화 | 기존 조회도 읽기 전용이었으므로 기존 조회 성능 향상을 주장하지 않음 |
| OSIV 비활성화 | 영속성 컨텍스트와 웹 응답 처리의 결합 감소 | DTO 변환이 서비스 내부에서 완료되는 현재 구조에 기반 |
| 저장·로그 경계 분리 | 로그 출력 중 DB 트랜잭션과 영속성 컨텍스트를 유지하지 않음 | 로그 시점의 자원 해제 통합 테스트 통과 |
| 오류 기본 정의 통합 | 코드·상태·기본 문구의 중복 및 변경 누락 가능성 감소 | 기존 맥락별 상태·문구는 오버로드로 유지 |
| 비밀번호 정책 상수화 | DTO 검증과 서비스의 바이트 제한을 명시적으로 관리 | 회원가입과 변경 API의 서로 다른 기존 정책 유지 |
| 안정적인 검증 메시지 | 메시지 순서·중복·빈 값 처리 일관성 확보 | Bean Validation의 실제 문구와 언어 설정은 그대로 사용 |
| 실패 경로 검증 | 부분 저장·토큰 추가 발급 등 회귀를 발견할 수 있는 검증 확장 | H2 기반 시나리오 검증이며 모든 운영 동시성을 증명하지 않음 |

응답 시간, 메모리 사용량, 처리량에 대한 벤치마크는 수행하지 않았다. 위 효과는 코드 구조 및 실행 테스트로 확인한 범위이다.

## 7. 테스트 확장 및 검증 결과

### 실행 이력과 집계 기준

리팩토링 완료 시 실제 실행한 최종 명령은 다음과 같다. 두 태스크를 한 Gradle 실행에서 수행했다.

```bash
./gradlew compileJava test
```

최종 결과는 `BUILD SUCCESSFUL`이며 test 태스크가 실제 실행되었다. 이번 문서 작성에서는 운영 코드와 테스트를 수정하지 않았으므로 빌드·테스트를 재실행하지 않았고, 기존 `backend/build/test-results/test/TEST-*.xml`을 재집계했다. XML의 테스트 실행일은 2026-10-05이며 문서 작성일과 구분한다.

| 테스트 클래스 | 변경 전 | 최종 | 검증 범위 |
|---|---:|---:|---|
| BackendApplicationTests | 1 | 1 | 애플리케이션 Context 초기화 |
| AuthIntegrationTests | 12 | 12 | 인증 전체 흐름, 동시 회전, 탈퇴 회원 재발급 차단·부작용, 오류 응답 |
| UserEntityTests | 2 | 2 | 프로필 부분 수정과 기본 상태 |
| UserIntegrationTests | 14 | 14 | 프로필·비밀번호·탈퇴·권한·Swagger·감사 시각 |
| JpaAuditingTests | 2 | 2 | 감사 시각 저장·갱신과 DTO UTC 변환 |
| JpaAuditingWebMvcTests | 1 | 1 | MVC Slice의 JPA Auditing 분리 |
| JwtTokenProviderTests | 6 | 6 | 토큰 서명·알고리즘·유효기간·유형·키 검증 |
| SecurityConfigTests | 4 | 6 | 공개·보호 경로, 만료 토큰 공통 응답, 미공개 경로 차단 |
| PasswordPolicyTests | 0 | 22 | 파라미터별 비밀번호·UTF-8 경계값 |
| ServiceTransactionTests | 0 | 4 | 실패 시 롤백과 로그 실행 경계 |
| GlobalExceptionHandlerTests | 0 | 4 | 메시지 정리·fallback·내부 오류 비노출 |
| **합계** | **42** | **74** | **실패 0, 오류 0, 건너뜀 0** |

테스트 수는 JUnit XML의 실행 사례 수이다. 파라미터화 테스트는 각 입력값을 한 사례로 집계한다. 기존 테스트의 Assertion 보강은 사례 수 증가와 구분한다.

### 주요 경계값·실패 시나리오

| 시나리오 | 확인 결과 |
|---|---|
| 비밀번호 7·21자 | 거부 |
| 비밀번호 8·20자 및 나머지 정책 충족 | 허용; 20자 문자열의 길이 자체도 명시적으로 확인 |
| 대문자·소문자·숫자·특수문자 누락 | 거부 |
| null·빈 문자열·공백·탭·개행·비ASCII | 비밀번호 변경 DTO에서 거부 |
| ASCII 72/73바이트, 한글 24/25자 | UTF-8 72바이트 이하와 초과를 구분 |
| 탈퇴 상태인데 RefreshToken이 DB에 남은 경우 | 403 / USER_WITHDRAWN; 기존 토큰 유지, 새 토큰 추가 없음 |
| 탈퇴 API가 RefreshToken을 폐기한 경우 | 재발급 시 401 / AUTH_INVALID_TOKEN |
| 미인증 요청 | 401 / AUTH_REQUIRED |
| 잘못된 토큰·Access 용도로 사용한 RefreshToken | 401 / AUTH_INVALID_TOKEN |
| 만료 AccessToken·만료 RefreshToken | 401 / AUTH_TOKEN_EXPIRED; 동일한 오류 JSON 구조 |
| 토큰 폐기 실패 중 비밀번호 변경·탈퇴 | 사용자 상태 변경 롤백, 기존 토큰 유지 |
| 회전 중 대체 토큰 저장 실패 | 기존 토큰 삭제 롤백 |
| 인증코드 로그 시점 | 활성 트랜잭션 없음, 영속성 컨텍스트 자원 바인딩 없음 |

### 검증 범위와 한계

| 검증 | 결과 |
|---|---|
| Java 컴파일 | 성공 |
| 전체 테스트 | 74개 통과 |
| 리팩토링 diff 공백 검사 | `git diff --check` 통과 |
| Entity·UserProfileResponse·ErrorResponse 비교 | 리팩토링 전 정의 유지 |
| Security 인가 경로·필터 등록 비교 | 리팩토링 전 코드 유지 |
| Swagger/H2 공개 경로 | 자동화 테스트 통과; H2 Console 기능 활성화 자체와는 별개 |
| MySQL / 실제 배포 환경 | 미실행 |
| 브라우저 수동 확인 / Android Emulator / 실제 기기 | 미실행 |
| 성능 벤치마크 | 미실행 |

## 8. 공통 계약 및 다른 담당자 영향

### 유지한 보안 경로

| 접근 정책 | 경로 |
|---|---|
| 공개 | `/api/v1/auth/**`, `/h2-console/**` |
| 공개 | `/swagger-ui/**`, `/swagger-ui.html`, `/v3/api-docs/**` |
| 인증 필요 | 그 외 `/api/v1/**` |
| 접근 거부 | 위 규칙에 포함되지 않는 나머지 경로 |

SecurityConfig의 변경은 오류 Enum 참조에 한정한다. Stateless 정책, 인가 규칙, 필터 등록 및 Swagger/H2 공개 경로를 변경하지 않았다.

### 유지한 API 구조

| 항목 | 영향 |
|---|---|
| 기존 패키지·클래스명·디렉터리 경로 | 이동·이름 변경 없음 |
| Endpoint·HTTP 상태·오류 코드 | 기존 값 유지 |
| ErrorResponse | `code`, `message`, `timestamp` 3개 필드와 타입 유지; details·status 등 추가 없음 |
| 필드 검증의 message | 사용자 요청에 따라 일반 문구에서 정리된 필드 문구로 상세화 |
| 잘못된 JSON의 message | 기존 일반 문구 유지 |
| JWT 규격·비밀번호 정책·DB 스키마·Dependency | 변경 없음 |
| 공통 계약 문서 | 수정 없음 |
| Android 및 다른 담당자의 코드 수정 | 필수 대응 없음; 오류 분기는 기존 계약대로 code 사용 |

필드 검증 message의 내용은 의도적으로 바뀌므로 모든 응답 문자열이 동일한 것은 아니다. 공통 계약 문서의 일반 오류 문구 예시는 그대로이며, 이번 작업은 그 스키마 안에서 사용자에게 전달할 검증 문구를 상세화했다. 이 보고서는 공통 계약 문서를 대체하지 않는다.

## 9. 남은 사항과 후속 작업

- 이번 리팩토링 범위에서 실패한 테스트나 미완료 구현은 없다.
- 기존 고정 개발용 JWT 기본값, 인증코드 로그, H2·DDL·SQL 로그 설정은 유지했다. 배포 환경의 Secret 주입·영속 DB·로그 정책 검토는 별도 작업으로 관리한다.
- 실제 이메일 발송이나 새로운 인증·비밀번호 정책은 추가하지 않았다. 기존 TBD를 이 작업에서 임의로 확정하지 않았다.
- 향후 Entity 연관관계가 추가되면 OSIV에 의존하지 않고 서비스 트랜잭션 안에서 필요한 데이터를 조회·변환하도록 설계해야 한다.
- 다음 단계는 변경분 코드 리뷰이다. 성능 개선 수치가 필요하면 별도의 부하·메모리 측정이 필요하다.
- 코드와 문서 모두 commit/push하지 않았다.
