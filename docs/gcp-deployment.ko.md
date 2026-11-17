# Google Cloud 시제품 배포·운영 안내 — 2026-11-17

현재 상태는 **실제 Google Cloud 배포 및 이메일·DB·티그리스 검증 완료**다. 본인 계정으로 `scare-prototype-261117` 프로젝트를 만들고 연결된 무료 체험 결제 계정을 사용했다. Gmail SMTP, Cloud SQL 저장, 실제 gpt-6-sol 피드백 3개와 서버 revision 교체 후 보존을 확인했다. [실제 배포 결과와 APK 사용법](gcp-live-report-2026-11-17.ko.md)을 먼저 확인한다. 기존 로컬 검증 이력은 [별도 결과](tigris-feedback-report-2026-11-17.ko.md)를 따른다.

## 배포 구성

```mermaid
flowchart LR
    App[Android 앱 / 기기 내 자세 분석] -->|HTTPS + JWT| Run[Cloud Run / Spring Boot]
    Run -->|IAM + 암호화 연결| SQL[(Cloud SQL / PostgreSQL 17)]
    Secrets[Secret Manager] --> Run
    Run -->|동의한 요약 측정값| AI[Tigris / gpt-6-sol]
    Run -->|TLS 587 또는 465| SMTP[외부 SMTP]
    Build[Cloud Build] --> Registry[Artifact Registry]
    Registry --> Run
```

| 항목 | 시제품 기본값 |
|---|---|
| 리전 | 서울 `asia-northeast3`; 서버와 DB를 같은 리전에 생성 |
| 서버 | 1 vCPU / 1 GiB, 최소 1 / 최대 1 인스턴스, CPU 상시 할당 |
| DB | PostgreSQL 17, Enterprise `db-f1-micro`, 단일 존, SSD 10 GB / 자동 증가 상한 30 GB |
| 복구 | 자동 일일 백업, 시점 복구, 인스턴스 삭제 보호 |
| DB 연결 | Cloud SQL Java Connector 1.31.0 + 전용 런타임 서비스 계정 |
| 비밀값 | DB 비밀번호, JWT 키, 티그리스 키, SMTP 사용자명·비밀번호를 Secret Manager로 주입 |
| 서버 프로필 | `postgresql,smtp,gcp`; Flyway V1~V4 실행 후 스키마 validate |
| 앱 연결 | 배포 후 생성된 HTTPS 주소로 Android 테스트 APK 빌드 |

현재 AI worker가 `@Scheduled`로 작업하므로 요청이 없는 시간에도 CPU가 필요하다. 최소 인스턴스 설정과 CPU 상시 할당을 함께 적용한다. DB에 저장한 작업·lease를 사용하므로 재시작 시 복구하는 기존 구조를 유지한다. 최대 인스턴스 설정은 배포·교체 과정까지 프로세스가 항상 하나임을 보장하지 않는다. 기존 DB 잠금·lease가 중복 게시를 제어한다. 상시 실행은 **기본 운영비가 발생**하며 무료 사용만을 가정하지 않는다. 실제 생성 전에 Cloud Run 상시 CPU/메모리, Cloud SQL, 스토리지·백업·빌드·외부 통신 비용을 [계산기](https://cloud.google.com/products/calculator)에서 확인하고 예산 알림을 설정한다. 예산 알림은 자동 과금 중단 기능이 아니다.

시제품은 장애 시 서비스가 잠시 중단될 수 있는 단일 존 구성이다. 다수 사용자 운영에 앞서 부하 측정과 DB 등급·HA·연결 수 검토가 필요하다. 운영 중 Flyway를 실행하는 앱 DB 사용자는 초기 생성 시 Cloud SQL 기본 내장 사용자 권한을 가진다. 정식 운영 전 마이그레이션용 계정과 일반 DML 계정 분리를 진행한다.

## 실제 변경

- `application-gcp.properties`: Cloud Run PORT 바인딩, 작은 커넥션 풀, Java Connector 속성, 외부 API 문서 비활성화, 정상 종료.
- `GET /status/live`: 인증 없이 `{"status":"UP"}`만 제공한다. DB·SMTP·티그리스까지 검사하는 종합 상태 API가 아니다. 다른 경로의 JWT 정책은 유지한다.
- `tools/gcp/deploy.py`: 기본은 오프라인 계획 출력이다. `--execute` 지정 시 선택 프로젝트·결제 상태 확인 → API 활성화 → 계정/권한 → Secret Manager → PostgreSQL → Cloud Build → Cloud Run → HTTPS 프로세스 상태 확인을 수행한다.
- 서버 빌드 소스는 `backend`와 DB 마이그레이션만 임시 디렉터리에 복사한다. `.env`, 캐시, 빌드 결과, Android는 업로드에서 제외한다. 이미지 digest와 Secret Manager의 숫자 버전을 고정한다.
- `tools/build-cloud-apk.ps1`: HTTPS 서버 상태 확인 후 해당 주소를 지정한 `dist/S-care-debug-cloud.apk`를 만든다. 개인 테스트용 debug APK이며 Play Store 서명·배포는 별도다.

운동 판정·점수 공식·기존 사용자 API·DB 스키마 변경은 없다. 공개 프로세스 상태 GET 경로만 추가했다. Android 개발자는 Cloud URL을 빌드 값으로 지정하고, 로컬 서버와 Cloud DB의 계정·기록은 별도라는 점을 확인한다.

## 계정·프로젝트 설정과 재배포 순서

### 이 PC에서 직접 배포할 때

`tools/configure_gmail.py`를 실행하면 이 PC의 임시 루프백 주소에 Gmail 설정 화면을 연다. 발급 결과 창의 실제 16자리 앱 비밀번호를 입력한다. Gmail의 앱 이름 목록에 보이는 문자열을 비밀번호로 취급하지 않는다. STARTTLS로 SMTP 로그인을 확인한 뒤 `.env.smtp`에 본인/SYSTEM 전용 권한으로 저장하며 메일을 발송하지 않는다. 입력값을 로그·채팅·URL에 넣지 않는다. 이 화면은 한 번 저장하면 종료한다.

공식 gcloud CLI의 본인 로그인 완료 후 로컬에서 다음 명령을 사용한다. `.env`의 티그리스 키와 `.env.smtp`의 Gmail 정보는 로컬에서 읽어 Secret Manager에만 전달하고, Cloud DB 비밀번호와 JWT 키는 새로 생성한다. 두 비밀 설정 파일은 업로드하지 않는다. CLI 로그인은 이 프로젝트의 `.build-tools/gcloud-config`에 분리한다.

```powershell
.\tools\gcp\deploy-local.ps1 -Project YOUR_PROJECT_ID
.\tools\gcp\deploy-local.ps1 -Project YOUR_PROJECT_ID -Execute
```

다음 Cloud Shell 절차는 대체 실행 방식이다.

1. 본인 Google Cloud 프로젝트를 만들거나 선택하고 결제를 연결한다. 표시 이름이 아닌 **프로젝트 ID**를 사용한다.
2. 본인 계정의 [Cloud Shell](https://shell.cloud.google.com/)을 연다. 서비스 계정 JSON 키 파일은 만들 필요가 없다. 필요한 프로젝트 권한이 없으면 관리자에게 요청한다. 이 스크립트는 API 활성화, 서비스 계정/IAM 정책, Secret Manager, Cloud SQL, Artifact Registry, Cloud Build, Cloud Run을 관리하는 권한이 필요하다. 조직 정책이 외부 공개 API나 리소스 생성 위치를 제한하면 해당 정책도 확인한다.
3. `dist/S-care-integrated.zip` 소스 패키지만 Cloud Shell로 업로드해 압축을 풀고 루트로 이동한다. 로컬 `.env`·사용자 DB·캐시·키 인증서 이미지는 업로드하지 않는다.
4. 실제 SMTP 호스트·발신주소·587 STARTTLS 또는 465 TLS를 준비한다. Mailpit은 로컬 수신함이므로 외부 회원가입 인증 메일을 보내지 못한다. SMTP 공급자의 발신자 확인과 앱 비밀번호 정책도 확인한다.
5. 구성만 먼저 출력한다. 이 단계는 계정 조회·리소스 생성·네트워크 호출을 하지 않는다.

```bash
python3 tools/gcp/deploy.py --project YOUR_PROJECT_ID \
  --smtp-host smtp.example.com --smtp-from sender@example.com
```

6. 프로젝트와 비용 구성을 확인한 뒤 동일 명령에 `--execute`를 붙여 실제 배포한다. 최초 실행 때 티그리스 키, SMTP 사용자명, SMTP 앱 비밀번호를 숨김 입력한다. 키는 채팅·명령 인자·소스 파일에 적지 않는다. DB 비밀번호와 JWT 키는 새 Cloud 환경용 난수로 생성한다.

```bash
python3 tools/gcp/deploy.py --project YOUR_PROJECT_ID \
  --smtp-host smtp.example.com --smtp-from sender@example.com --execute
```

다른 프로젝트의 전역 `gcloud config`를 바꾸지 않고 모든 리소스 명령에 프로젝트 ID를 지정한다. 기존 secret은 새로 회전하지 않고 활성 숫자 버전을 재사용한다. 기존 DB 사용자의 비밀번호도 자동 초기화하지 않는다. 로컬 DB의 기존 회원·운동 기록은 자동 이전하지 않는다. 첫 Cloud DB는 새로 시작하며, 이관이 필요하면 별도 백업·복원 계획이 필요하다.

7. 배포 성공 시 `dist/gcp-deployment.json`에 URL·revision·이미지 digest·secret 버전 참조만 저장한다. 비밀값은 저장하지 않는다. 해당 URL로 Windows에서 다음을 실행한다.

```powershell
Set-Location C:\dev\s_care
.\tools\build-cloud-apk.ps1 -BaseUrl https://YOUR_SERVICE.run.app
```

## 배포 후 확인과 복구

HTTPS 프로세스 상태 성공은 전체 기능 검증을 의미하지 않는다. 실제 기기에서 이메일 수신 → 인증·회원가입·로그인 → 운동 종료·기록 저장 → 동의 후 AI 피드백 → 앱 재로그인·기록 재조회 → 서버 revision 교체 후 기록 유지 순으로 확인한다. 다른 계정의 기록에 접근되지 않는지도 확인한다. 배포 결과 파일에는 이 검증을 `NOT_RUN`으로 기록하고 실제 실행 후 별도로 갱신한다.

실패하면 원본 DB·secret을 자동 삭제하지 않는다. 이미 만든 유료 리소스가 남을 수 있으므로 Console에서 생성 상태와 비용을 확인한다. 같은 prefix로 재실행하면 기존 리소스를 재사용한다. 이름이 겹치는 기존 DB의 버전/리전이 다르면 중단한다. 기존 DB 비밀번호와 저장된 secret이 불일치하면 운영자가 복구해야 하며 자동 비밀번호 초기화를 하지 않는다. IAM 전파 지연이나 할당량 오류 역시 Console의 빌드/서비스 오류를 확인하고 다시 실행한다.

롤백은 Cloud Run → 해당 서비스 → **이전 정상 revision으로 트래픽 전환**한다. DB 마이그레이션을 자동 되돌리지 않는다. 이후 스키마 변경 시 이전 서버의 호환성을 확인해야 한다. 기존 정상 배포 전의 초기 배포 실패에는 이전 revision이 없다. 리소스 정리는 데이터 백업 후 Console에서 별도로 수행하며, Cloud SQL 삭제 보호는 의도적인 별도 해제가 필요하다. Cloud Run만 중단해도 Cloud SQL·디스크 비용은 계속 발생한다.

## 검증 범위

서버 회귀 테스트와 JAR 빌드, 공개 프로세스 상태 경로/인증 경계, GCP 프로필 바인딩과 Connector 클래스 로딩, 배포 스크립트 안전 검증을 수행했다. 실제 Cloud Build, Cloud Run, Cloud SQL 연결, Gmail 인증 메일 수신·코드 확인·가입·로그인, 기록 저장·중복 요청 처리, 합성 측정값의 실제 GPT 피드백과 서버 revision 교체 후 보존을 검증했다. Cloud URL APK 빌드도 완료했다. 실제 Android 기기의 카메라·화면 동작은 아직 검증하지 않았다. 로컬 Docker 실행은 이 단계에서 수행하지 않았다.

서버는 **277개 중 276개 통과 / 조건부 1개 건너뜀**, 현재 배포 안전 테스트는 **9개 통과**다. 격리된 PostgreSQL/로컬 SMTP 검증은 [준비 당시 결과](../tools/audit/gcp-preparation.json), 실제 Cloud 기능 검증은 [배포 검증 결과](../tools/audit/gcp-live-verification.json)를 따른다. Android **610개 통과** 결과를 Gradle 캐시로 재사용해 Cloud URL APK를 빌드했고, 해당 HTTPS 주소가 APK 바이트코드에 포함됨을 확인했다. 실제 기기 검증은 별도로 남아 있다.

참고: [Cloud Run CPU와 과금](https://docs.cloud.google.com/run/docs/configuring/billing-settings), [Cloud Run → Cloud SQL 연결](https://docs.cloud.google.com/sql/docs/postgres/connect-run), [Java Connector JDBC](https://github.com/GoogleCloudPlatform/cloud-sql-jdbc-socket-factory/blob/main/docs/jdbc.md), [Cloud Run health checks](https://docs.cloud.google.com/run/docs/configuring/healthchecks), [Cloud Build 전용 계정](https://docs.cloud.google.com/build/docs/securing-builds/configure-user-specified-service-accounts).
