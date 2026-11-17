> 2026-11-17 업데이트: 사용자 허가 키로 실제 gpt-6-sol 호출과 DB/서버 재시작 후 피드백 조회를 확인했습니다. 상세 결과는 [실호출 보고서](tigris-feedback-report-2026-11-17.ko.md)를 확인하세요.

# 티그리스 GPT 회원 피드백 연결

2026-11-17 기준. [사용자가 지정한 가이드](https://jiso.engintruder.co.kr/static/aiplus-guide.html)의 GPT 대화 API를 기존 Spring 서버에 연결했다. 별도의 Python 프록시나 교실 내부 IP는 필요하지 않다.

## 사용 흐름

1. 운동을 정상 완료하고 PostgreSQL에 세트·선택 각도를 저장한다. AI와 무관하게 기록 저장은 완료된다.
2. 완료 화면 또는 기록 상세에서 **티그리스 AI 운동 피드백**을 확인한다.
3. 처음에는 전송 항목을 읽고 **동의하고 피드백 받기**를 누른다. 동의 전에는 외부 전송하지 않는다.
4. 서버가 GPT 피드백을 비동기로 생성한다. 앱은 대기·완료·측정 부족·설정 오류·실패를 구분한다. 화면 이탈은 서버의 생성 작업을 취소하지 않는다.
5. 결과와 모델·프롬프트 버전이 PostgreSQL에 저장되어 재조회·재시작 후에도 유지된다. 이미 생성된 같은 기록을 조회·요청하면 기존 결과를 사용한다.
6. **동의 철회 및 저장된 AI 피드백 삭제**를 누르면 회원의 서버 AI 피드백을 지우고 새 전송을 중단한다. 진행 중 응답은 동의 세대를 다시 검사해 폐기한다. 운동 기록·각도는 삭제하지 않는다. 탈퇴도 같은 경계를 적용한다.

동의는 기록 저장의 조건이 아니다. 이름·이메일·토큰·프로필·시각·사진·영상·프레임 스트림은 티그리스 요청에 넣지 않는다. 전송 항목은 운동 종류와 대표 측정의 세트/반복 번호·각도 및 허용 코칭 문장뿐이다. 이미 외부로 보낸 데이터의 제공사 보관/삭제는 이 앱이 보장하지 않는다.

## GPT 설정

가이드의 기본 GPT 모델을 그대로 사용한다.

```dotenv
POSE_AI_MODE=member
AIPLUS_API_KEY=발급받은_티그리스_API_키
AIPLUS_MODEL=gpt-6-sol
AIPLUS_TIMEOUT=180
```

- 키는 프로젝트 루트 `.env` 또는 서버 환경변수에만 넣는다. `.env`는 Git·소스 ZIP에서 제외한다. Android에 키를 넣지 않는다.
- Compose는 이 환경변수를 서버로 전달한다. `docker compose up -d --build`로 적용한다.
- 네이티브 실행은 `powershell -File tools/run-backend.ps1`로 루트 `.env`를 읽거나, IDE/셸에서 변수를 설정해 실행한다. Spring이 `.env`를 자동으로 읽는다고 가정하지 않는다.
- 게이트웨이는 `https://ai.tigrison.com/gateway/api-legacy/ai/chatgpt/completions`로 고정한다. `x-api-key` 헤더와 `model`, `messages`, `stream:false` 형식을 쓴다. 클라이언트에서 모델·외부 URL을 받지 않는다.
- 가이드의 GPT 허용 목록은 `gpt-6-sol`, `gpt-6-luna`, `gpt-6-astra`, `gpt-6.1-sol`, `gpt-5.4`, `gpt-5.6-luna`다. 기본값은 `gpt-6-sol`이며 실제 계정의 모델 사용 권한은 실호출로 확인해야 한다.
- 키가 없거나 모델 설정이 맞지 않으면 운동 기록은 저장하고 AI 패널에서 설정 필요 상태를 표시한다. 가짜 피드백을 성공으로 반환하지 않는다.

## 기존 점수와의 관계

회원 피드백은 시험용 점수 활성화 여부와 독립적으로 작동한다. 기존 운동 판정 기준과 기록의 score 필드를 바꾸지 않았다. 시험 채점이 비활성일 때 새 점수를 만들어 내지 않는다.

대표 세트의 실제 측정 사실은 서버에서 문장으로 붙인다. GPT는 근거를 선택하고 해당 근거에 허용한 코칭 문장을 선택한다. 수신 문장이 허용 범위를 벗어나거나 근거 ID가 틀리면 성공 피드백으로 저장하지 않는다. 정상/비정상·진단·측정하지 않은 관측을 GPT가 자유롭게 확정하는 기능은 아니다.

이는 완성된 의학적 자세 점수 공식이나 전체 프레임 평가를 추가한 것이 아니다. 첫/중간/마지막 대표 세트의 관측을 최대 9개 보내고, 모델이 선택한 최대 5개 응답을 검증한다. 일반적인 요청에는 최대 3개 팁을 생성하도록 지시한다.

## API·DB 변경

- `GET /api/v1/users/me/ai-feedback-consent`: 동의·세대·정책 버전·서버 연결 가능 여부·모델.
- `PUT /api/v1/users/me/ai-feedback-consent`: `{"enabled":true,"policyVersion":"exercise-feedback-v1"}`. 철회는 enabled=false다.
- `GET /api/v1/exercise-records/{id}/pose-evaluation`: 저장된 피드백과 생성 상태를 조회한다.
- `POST /api/v1/exercise-records/{id}/pose-evaluation`: 동의 후 생성/재요청, 202 응답. 같은 READY/대기 작업을 중복 생성하지 않는다. 실패 재요청은 최초 요청 후 5분 제한을 둔다.
- 새 상태 `CONSENT_REQUIRED`, `CONFIGURATION_REQUIRED`를 추가한다. AI 성공은 `aiStatus=READY`와 검증된 feedback이 함께 있을 때다. 시험용 점수와 AI 성공은 별개다.
- V4는 동의 테이블과 동의 세대·모델·프롬프트·요청 시각 컬럼을 추가하고 기존 PostgreSQL 상태 CHECK 제약을 확장한다. V1~V3를 수정하지 않는다.
- 동의·탈퇴·작업은 회원 행부터 잠근다. 외부 HTTP는 DB 트랜잭션 밖에서 호출하고, 게시 시 회원 상태·동의 세대·작업 임대 토큰을 재검사한다.
- 일시 오류는 기존 총 3회·5초/10초 재시도를 사용한다. GPT 최대 대기 180초에 맞춰 작업 임대는 210초다. Cloud Run 배포에서는 이 폴링 작업을 실행할 CPU/작업 구성을 따로 마련해야 한다.

## 검증과 실제 호출

검증 상태는 [이번 작업 보고서](tigris-feedback-report-2026-11-17.ko.md)를 확인한다. 모의 응답 검증을 실제 티그리스 호출 성공으로 해석하지 않는다.

```powershell
# 일반 회귀
cd backend
.\gradlew.bat test bootJar
cd ..\android
.\gradlew.bat testDebugUnitTest assembleDebug assembleDebugAndroidTest
cd ..

# 새 로컬 PostgreSQL 클러스터에서 모의 GPT 저장·동의·재시작 검사
python backend/scripts/verify_integrated.py --pg-bin "PostgreSQL의 bin 경로" --member-ai-tests

# 실제 티그리스 호출: AIPLUS_API_KEY를 현재 프로세스 환경에 설정한 뒤 실행
# 키를 인자에 넣지 않는다. 합성 운동 데이터만 보내며 기존 사용자 DB를 사용하지 않는다.
python backend/scripts/verify_integrated.py --pg-bin "PostgreSQL의 bin 경로" --tigris-live
```

루트 `.env`를 직접 읽어 실호출하려면 `powershell -File tools/verify-tigris-live.ps1 -PgBin "PostgreSQL의 bin 경로"`를 사용한다. 다른 파일이면 `-EnvironmentFile "경로"`를 추가한다. 키를 명령줄 인자로 받거나 출력하지 않는다.

실호출 검사는 한 합성 기록만 명시적으로 요청한다. 일시 실패 시 서버 재시도 정책에 따라 최대 3번 전송할 수 있다. 성공 시 실제 피드백의 DB·서버 재시작 후 동일 응답까지 검사하며, 키·JWT·인증번호·피드백 원문을 콘솔에 출력하지 않는다.
