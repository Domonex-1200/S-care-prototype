# [S-care] 백엔드 연동 가이드 & 팀 회의 안건

> 과거 작업/회의 기록: 아래 구현 범위·테스트 수·미결정 목록은 원문 작성/갱신 당시의 기록이다.
> 최신 코드 기준 상태와 미해소 항목은 [현재 구현 현황](current-implementation-status.md), 후속 순서는 [로드맵](development-roadmap.md)을 확인한다.
> 원문의 내용과 결과는 보존하며 현재 검증 결과로 재사용하지 않는다.

- 작성일: 2026-10-06 (Asia/Seoul)
- 목적: 나 진료 때문에 회의 빠져서 미리 안건 남김 + 새로 만든 Auth/User API 직접 돌려보는 가이드
- 백엔드 상태: main 브랜치 머지 완료. 테스트 74개 싹 다 통과해서 안정화 끝남
- 공통 계약: docs/api-contract.md

---

## 1. 팀 회의 때 결정해 줘야 하는 안건들

지금 유저 관리, 가입/로그인, 프로필 수정/탈퇴, 토큰 재발급 흐름까지 백엔드 쪽은 다 짜뒀어. 다음 기능 넘어가려면 이번 회의에서 꼭 정해줘야 하는 게 4가지 있음.

### ① 운동 기록 & 자세 분석 데이터 규격 (중요)

- 상황: 온디바이스(Android)에서 실시간 영상 분석하고 자세 평가 돌리잖아. 끝나고 백엔드로 어떤 데이터 넘겨줄지 스키마 합의가 필요함.
- 정해야 할 것:
  - 전송 단위: 한 세트 끝날 때마다 바로 쏠 건지 vs 운동 세션 다 끝나고 요약본으로 한 번만 쏠 건지
  - 수집 데이터 필드: 운동 종목(스쿼트, 플랭크 등), 횟수, 총 운동 시간, 프레임/부위별 정확도 점수, 잘못된 자세 태그 목록 등
  - 피드백: 안드 쪽에서 넘겨줄 수 있는 필드 목록 확정해 주면 될 것 같음.

### ② 소셜 로그인(OAuth2) 어떻게 할지

- 정해야 할 것:
  - 어디 지원할지: 카카오, 구글, 네이버 중에 진짜 쓸 것만 확정하자.
  - 인증 흐름:
    - 방식 A (추천): 안드 앱에서 각 플랫폼 SDK로 로그인 먼저 따고 백엔드로 토큰 넘기기 → 백엔드가 회원가입/로그인 처리하고 우리 JWT 발급
    - 방식 B: 웹뷰로 리다이렉트 태우는 방식

### ③ 이메일 인증 메일 진짜 쏠지

- 현재 구현: 개발 편하게 하려고 실제 메일 안 보내고 스프링 서버 콘솔 로그(log.info)에 6자리 인증코드 찍히게 해 둠.
- 정해야 할 것:
  - 배포/테스트 단계에서 AWS SES나 Gmail 붙여서 진짜 메일 가게 만들지, 아니면 지금처럼 콘솔 확인용 mock 유지할지

### ④ 배포 환경이랑 인프라

- 정해야 할 것:
  - 지금 쓰는 H2 인메모리 DB 말고 실제 MySQL 띄울 시점이랑 AWS EC2/RDS 쓸지 도커 쓸지 계정이랑 비용 정하기

---

## 2. 안드로이드 팀을 위한 로컬 서버 실행법

### 로컬 서버 띄우기

1. 최신 main 브랜치 땡겨오기:

   ```bash
   git switch main
   git pull origin main
   ```

2. 서버 실행 (backend/ 폴더 안에서):

   ```bash
   ./gradlew bootRun
   ```

3. 잘 떴는지 확인: 브라우저로 http://localhost:8080/swagger-ui/index.html 들어가 보기

---

## 3. Swagger UI로 API 직접 돌려보는 순서

### [1단계] 이메일 인증 & 회원가입

1. `POST /api/v1/auth/email/send-code`
   - Body: `{"email": "tester@scare.com"}`
   - 응답: 204 No Content
   - 확인: 서버 돌아가는 콘솔 창에 6자리 코드 찍힌 거 확인 (Email verification code for ...)
2. `POST /api/v1/auth/email/verify-code`
   - Body: `{"email": "tester@scare.com", "verificationCode": "콘솔에찍힌6자리"}`
   - 응답: 204 No Content
3. `POST /api/v1/auth/signup`
   - Body: `{"email": "tester@scare.com", "password": "Password123!"}`
   - 응답: 201 Created & 가입된 유저 프로필 리턴

---

### [2단계] 로그인 & Swagger 토큰 등록

1. `POST /api/v1/auth/login`
   - Body: `{"email": "tester@scare.com", "password": "Password123!"}`
   - 응답: 200 OK
   - 할 일: 응답으로 온 accessToken 값 복사
2. Swagger Authorize 등록
   - Swagger 오른쪽 위 초록색 Authorize 버튼 클릭
   - 앞에 Bearer 붙이지 말고 복사한 토큰 값만 쏙 넣고 Authorize 클릭

---

### [3단계] 프로필 수정 & 신체 스펙 입력

1. `PATCH /api/v1/users/me` (프로필 다 넣기)
   - Body:

     ```json
     {
       "nickname": "헬스지킴이",
       "gender": "MALE",
       "height": 178.5,
       "weight": 72.0,
       "birthDate": "2000-01-01"
     }
     ```

   - 응답: 200 OK & 바뀐 프로필 데이터 리턴
2. `GET /api/v1/users/me` (조회 확인)
   - Execute 눌러서 신체 스펙이랑 createdAt, updatedAt 잘 들어갔나 확인
3. `PATCH /api/v1/users/me` (일부만 수정해 보기)
   - Body: `{"weight": 74.5}`
   - 응답: 200 OK, 기존 닉네임이나 키 안 날아가고 몸무게만 74.5로 쏙 바뀌는지 확인

---

### [4단계] 비밀번호 변경 & 재로그인

1. `PATCH /api/v1/users/me/password` (에러 방어 확인)
   - Body (이전이랑 똑같은 비번): `{"currentPassword": "Password123!", "newPassword": "Password123!"}`
   - 응답: 400 Bad Request 터지는지 확인
2. `PATCH /api/v1/users/me/password` (진짜 변경)
   - Body: `{"currentPassword": "Password123!", "newPassword": "NewPassword456@"}`
   - 응답: 204 No Content
3. `POST /api/v1/auth/login` (새 비번으로 로그인)
   - Body: `{"email": "tester@scare.com", "password": "NewPassword456@"}`
   - 응답: 200 OK & 새 토큰 잘 나오는지 확인

---

### [5단계] 회원 탈퇴 & 로그인 막히는지 확인

1. `DELETE /api/v1/users/me`
   - Execute 클릭
   - 응답: 204 No Content
2. 탈퇴한 계정으로 로그인 시도
   - `POST /api/v1/auth/login` 다시 쏴보기
   - 응답: 403 Forbidden (USER_STATUS_WITHDRAWN)으로 튕겨내는지 확인

---

## 4. 안드 연동할 때 꼭 볼 것들

- API 명세: 최신 Request/Response 스펙이나 에러 코드는 docs/api-contract.md 기준으로 보면 됨.
- 에뮬레이터 주소: 로컬 PC 서버 접속할 때 http://10.0.2.2:8080 쓰면 돼.
- 에러 처리: 에러 터지면 무조건 `{"code": "...", "message": "...", "timestamp": "..."}` 요렇게 가니까 code 필드로 분기 치면 편할 거야.
