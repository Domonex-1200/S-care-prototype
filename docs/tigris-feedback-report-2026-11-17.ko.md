# 티그리스 GPT 피드백 작업 결과

## 현재 상태

일반 회원의 **동의 → GPT 요청 → 응답 검증 → PostgreSQL 저장 → 완료 화면/기록 상세 표시** 경로를 구현했다. 기본 모델은 사용자 지정 가이드의 `gpt-6-sol`이다. 기존 운동 판정·점수 공식과 기록 저장 성공 여부는 AI 성공과 분리해 유지한다.

**실제 티그리스 호출과 PostgreSQL 영속 검증을 완료했다.** 사용자가 제공하고 사용을 허가한 키를 서버 전용 `.env`에 설정했다. 키는 로그·APK·소스 ZIP에 넣지 않았으며 파일 권한을 현재 사용자와 SYSTEM으로 제한했다. [실호출 상태](../tools/audit/tigris-live-status.json), [재시작 검증 결과](../tools/audit/tigris-live-results.json)를 확인한다.

## 구현 내용·변경 파일

- 서버: `MemberGptFeedback`, `MemberFeedbackProvider`, `TigrisSettings`로 GPT 가이드 형식의 서버 전용 호출 경로를 추가했다. 기존 합성 전용 공급자도 유지했다.
- 동의: `AiConsentService`, `AiConsentController`, `AiFeedbackConsent`와 V4 마이그레이션을 추가했다. 동의 철회·탈퇴 중 도착한 응답은 저장하지 않으며 기존 서버 AI 피드백도 삭제한다.
- 작업: 기존 영속 평가 큐를 재사용해 점수 비활성 상태에서도 회원 피드백을 생성한다. 소유권 검사·임대 토큰·동의 세대·제한된 재시도와 중복 요청 방지를 적용했다.
- 앱: `AiFeedbackApi`, `AiFeedbackRepository`, `AiFeedbackViewModel`, `AiFeedbackPanel`을 추가하고 운동 완료·기록 상세에 연결했다. 동의/철회, 생성 대기, 실패, 설정 필요, 측정 부족과 조회 복구를 표시한다.
- 설정: 루트와 서버 `.env.example`, Compose에 GPT 모델·키·타임아웃 설정을 추가했다. 키는 APK와 소스 ZIP에 포함하지 않는다.
- 테스트: `MemberAiFeedbackIntegrationTests`, `AiFeedbackFlowTest`, 독립 PostgreSQL 검증 옵션과 실제 티그리스 합성 데이터 실호출 옵션을 추가했다.

세부 API·전송 항목·사용법은 [연동 안내](tigris-member-feedback.ko.md)를 확인한다.

## 검증

- [전체 회귀 및 PostgreSQL 테스트 결과](../tools/audit/tigris-test-results.json): 서버 274개, Android 610개 통과. 서버의 기존 조건부 검사 1개는 제외하며, 별도 실제 PostgreSQL 회원 AI 검사 4개를 실행했다.
- 서버 JAR, Android 앱 및 기기 테스트 APK를 빌드했다. 기기 테스트 APK를 실제 기기에서 실행한 것은 아니다.
- [실제 PostgreSQL 검증](../tools/audit/tigris-postgres-results.json): V3→V4 업그레이드, 기존 계정·네 운동 기록 보존, 동의·검증된 모의 GPT 피드백의 영속 저장을 확인했다.
- DB와 서버를 모두 재시작한 후 저장된 동의와 피드백을 인증된 HTTP API로 동일하게 조회했다.
- 동의 전 외부 요청 없음, 같은 기록 중복 생성 없음, 모델의 허용되지 않은 관측/문장 거부, 동의 철회·탈퇴 중 늦은 응답 폐기, 다른 회원 조회/생성 404, 미인증 401을 확인했다.
- 앱에서 동의 후 생성·폴링, 철회 중 폴링 취소, 화면 이탈 후 늦은 응답 무시, 계정 변경 시 응답 차단, 측정값 없는 과거 기록 안내를 검사했다.
- 모의 응답 검사와 별도로 실제 `gpt-6-sol`을 합성 운동 한 건에 호출했다. 검증된 AI 피드백이 저장됐고 PostgreSQL과 서버를 모두 재시작한 뒤 동일 응답과 동의 상태를 확인했다. 외부 이메일은 보내지 않았다.

## 공통 계약 변경과 다른 담당자 영향

- 동의 GET/PUT와 기록별 평가 POST를 추가했다. 기존 평가 GET에는 모델 이름을 추가했다.
- 점수가 없을 때 `approval=NOT_SCORED`, score=null을 반환한다. 기존 시험 점수 활성화 경로는 유지한다.
- PostgreSQL V4의 테이블·컬럼·상태 CHECK 제약을 적용해야 한다. V1~V3 SQL은 수정하지 않았다.
- Android와 서버를 함께 갱신하고 서버에 티그리스 발급 키를 설정해야 한다. 새 의존성이나 Android 권한은 추가하지 않았다.

## 남은 확인

1. 실제 티그리스 키 설정과 `gpt-6-sol` 호출 권한·응답 형식·피드백 저장/재시작 조회는 확인했다. 현재 로컬 `.env`는 서버 설정이며 Git/ZIP 공유 대상이 아니다.
2. 실제 개인 운동 데이터로 호출한 것은 아니다. 이번 실검증의 데이터는 합성 측정값이며, 실기기 운동 정확도는 별도 확인한다.
3. 실기기 카메라를 사용한 운동 완료→동의→피드백 표시를 확인해야 한다.
4. Google Cloud 배포는 아직 진행하지 않았다. 요청이 없는 동안에도 영속 AI 작업이 실행될 환경 구성이 필요하다.

## 재현

모의 검증은 `python backend/scripts/verify_integrated.py --pg-bin <PostgreSQL bin> --member-ai-tests`로 실행한다.

이번 V3 업그레이드 검사에는 `--upgrade-from-jar .build-tools/baseline-v3/S-care-backend.jar --upgrade-auth-tickets`를 추가했다. 기존 바이너리는 현재 PC에만 보관하며 배포 소스 ZIP에는 포함하지 않는다.

실제 키 설정 후에는 같은 검사에서 `--member-ai-tests` 대신 `--tigris-live`를 사용한다. 독립 테스트 DB의 합성 운동 한 건만 명시적으로 요청하고 재시작 후 저장 결과까지 검사한다.


## 실제 호출 확인

- 확인 시각: 2026-11-17T06:31:53.599387+09:00
- 실제 모델: `gpt-6-sol`
- 최종 상태: `evaluationStatus=READY`, `aiStatus=READY`
- 검증된 피드백: 3개
- 서버 작업 시도: 1회
- DB와 서버 재시작 후 같은 기록 ID의 동일 피드백 조회 확인
- 키·인증번호·JWT·AI 원문은 공유 보고서에 기록하지 않음
