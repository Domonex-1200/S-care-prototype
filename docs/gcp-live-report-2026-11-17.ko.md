# Google Cloud 실제 배포 결과 — 2026-11-17

**배포 완료. 실제 Gmail 이메일 인증, Cloud SQL 저장, 티그리스 GPT 피드백, 서버 교체 후 보존까지 통과했다.**

| 항목 | 실제 값 |
|---|---|
| 프로젝트 이름 / ID | S-care Prototype / `scare-prototype-261117` |
| 리전 | 서울 `asia-northeast3` |
| API 서버 | `https://scare-api-jjdndxbkmq-du.a.run.app` |
| 공개 프로세스 상태 | [GET /status/live](https://scare-api-jjdndxbkmq-du.a.run.app/status/live), `{"status":"UP"}` |
| 서비스 / 현재 revision | `scare-api` / `scare-api-00002-gcm`, 트래픽 100% |
| DB | Cloud SQL PostgreSQL 17 / `scare-postgres` / `scare_db` |
| 서버 크기 | 1 vCPU / 1 GiB / 최소 1, 최대 1 / CPU 상시 할당 |
| DB 크기 | Enterprise `db-f1-micro`, 단일 존, 백업·시점 복구·삭제 보호 |
| 메일 | Gmail SMTP / STARTTLS 587 / 앱 비밀번호 |
| AI | Tigris `gpt-6-sol`, 합성 스쿼트 측정값으로 피드백 3개 확인 |
| Android APK | `dist/S-care-debug-cloud.apk`, 개인 테스트용 debug 서명 |

API 서버는 Android용 백엔드다. 서버 루트에 웹 앱 화면을 제공하지 않으며, 웹 브라우저에서 상태만 확인하려면 위 `/status/live`를 사용한다. 회원 기능은 JWT 인증을 요구한다. GCP 프로필에서는 Swagger/OpenAPI를 제공하지 않는다.

## 계정 설정에서 실제로 진행한 일

1. 사용자가 본인 Google 계정으로 콘솔에 로그인했다.
2. 새 `S-care Prototype` 프로젝트를 만들었다. 생성 시 연결된 무료 체험 결제 계정과 크레딧·남은 기간을 확인했다. 유료 계정 업그레이드는 수행하지 않았다.
3. 사용자가 Google 계정의 앱 비밀번호를 만들고 비공개 로컬 입력 화면에 Gmail 정보를 저장했다. 앱 비밀번호 관리 목록의 항목은 앱 이름이며, 실제 비밀번호는 발급 직후 별도 창에서 확인하는 16자리 값이다.
4. 공식 gcloud CLI 593.0.0 아카이브를 프로젝트 도구 폴더에 받고 공식 SHA256을 확인했다. 사용자가 공식 Google 인증 창에서 CLI 연결을 완료했다. 다른 프로젝트의 전역 CLI 설정은 변경하지 않고 이 프로젝트의 전용 설정 폴더를 사용한다.
5. 전용 런타임·빌드 서비스 계정을 만들고 필요한 역할을 연결했다. DB 비밀번호와 JWT 키를 새로 생성했으며 티그리스·SMTP 정보와 함께 Secret Manager에 저장했다.
6. Cloud SQL 생성 → 앱 DB/사용자 → Cloud Build → Artifact Registry → Cloud Run 순으로 배포했다. 앱 설정에는 Secret Manager의 숫자 버전을 고정하고 이미지도 digest로 고정했다.

티그리스·SMTP 비밀값은 `.env`, `.env.smtp`에서 로컬로 읽어 Secret Manager에만 전달했다. 두 파일, CLI 로그인 정보, 검증 계정 비밀번호·토큰은 소스 ZIP·서버 이미지 빌드 입력·APK에 포함하지 않는다. 본인/SYSTEM 전용 파일 권한을 확인했다. 서비스 계정 JSON 키 파일은 만들지 않았다. 시스템 Python의 빈 CA 저장소 문제가 있어 네이티브 Windows Python의 신뢰 저장소로 인증서를 검증했으며 TLS 검증을 끄지 않았다.

## 실제 기능 검증

- 실제 Cloud 서버에서 본인 Gmail의 테스트용 +별칭으로 S-care 인증 메일을 발송했다. 사용자가 받은 6자리 코드를 로컬 검증 화면에 직접 입력하여 코드 확인 → 회원가입 → 로그인까지 통과했다. 일반 Gmail 주소의 앱 회원가입 자리는 사용하지 않았다.
- 합성 스쿼트 24회 / 2세트 / 관절 각도를 Cloud SQL에 저장하고 같은 데이터가 조회됨을 확인했다. 같은 후보 ID 재전송은 동일 기록을 반환하고 내용이 다른 재전송은 409로 거부했다. 인증 없는 회원 API 접근은 401로 거부했다.
- 외부 전송 동의 후 실제 Tigris GPT 피드백이 `READY`가 되고 **피드백 3개**가 저장됨을 확인했다. 실제 운동 영상·개인 신체정보는 사용하지 않았다. 기존 점수 공식은 변경하지 않았으며 AI는 별도 코칭이다.
- 같은 서버 이미지와 비밀키로 revision을 `00001-kmk`에서 `00002-gcm`으로 교체했다. **이전 JWT가 계속 유효하고, 로그인·운동 기록·AI 피드백이 동일하게 조회됨**을 확인했다. 이 검증은 Cloud 서버 교체이며 Cloud SQL 인스턴스를 강제로 재시작한 검증은 아니다. DB 자체 재시작 검증은 이전의 격리된 로컬 PostgreSQL 검증 이력을 따른다.
- Cloud Build 성공, Cloud Run Ready, CPU 상시 할당, 전용 실행 계정, 비밀값 5개의 숫자 버전 고정을 확인했다. 검증 시 서버 ERROR 로그는 없었다.
- Cloud URL APK를 빌드하고 APK 바이트코드에 실제 HTTPS 주소가 들어 있음을 확인했다. Android 610개 회귀 테스트의 통과 결과를 Gradle 캐시로 재사용했다.

근거: [배포 메타데이터](../dist/gcp-deployment.json), [실제 기능 검증](../tools/audit/gcp-live-verification.json), [최종 상태](../tools/audit/gcp-live-status.json). `dist`의 배포 메타데이터는 로컬 산출물이며 소스 ZIP에는 포함하지 않는다.

## 앱 설치와 다음 확인

1. Android 기기에 `dist/S-care-debug-cloud.apk`를 전달해 설치한다.
2. 새 Cloud DB에 앱 회원가입을 하고 Gmail 인증을 완료한다. 로컬 서버의 기존 계정·운동 기록은 자동 이전하지 않았다. 테스트용 +별칭 계정은 검증 전용이다.
3. 스쿼트·런지·푸시업·플랭크의 카메라, 반복/유지 시간, 종료, 기록 상세, 피드백 요청을 실제 기기에서 확인한다.
4. 앱 완전 종료·재로그인 후 기록과 피드백이 유지되는지 확인한다.

실기기 카메라·전체 화면 흐름은 아직 검증하지 않았다. Google Play 배포용 release 서명이나 스토어 등록도 이번 범위가 아니다. 기존 운동 분석·점수 공식·DB 스키마와 기존 회원 API 계약은 유지했다.

## 관리와 비용

- [Cloud Run 관리](https://console.cloud.google.com/run?project=scare-prototype-261117), [Cloud SQL 관리](https://console.cloud.google.com/sql/instances?project=scare-prototype-261117), [Secret Manager](https://console.cloud.google.com/security/secret-manager?project=scare-prototype-261117), [결제 확인](https://console.cloud.google.com/billing?project=scare-prototype-261117)에서 같은 계정으로 확인한다.
- 실제 배포 시점에 콘솔은 무료 체험 크레딧 **₩402,977 / 90일**을 표시했다. 현재 잔액·사용액은 결제 화면을 확인한다. 상시 Cloud Run과 Cloud SQL이 크레딧을 사용하며 향후 유료 전환 시 운영비가 발생한다. 유료 전환이나 장기 약정은 자동으로 진행하지 않았다.
- 예산 알림은 아직 생성하지 않았다. 결제 → Budgets & caps에서 원하는 프로젝트·금액을 정한다. 예산 알림만으로 리소스가 자동 중지되지는 않는다.
- 재배포는 [배포·복구 안내](gcp-deployment.ko.md)를 따른다. 현재 프로젝트에서 `tools/gcp/deploy-local.ps1 -Project scare-prototype-261117 -Execute`를 사용하면 기존 DB·비밀값을 재사용한다. 데이터 보존을 위해 DB 비밀번호·JWT 키를 임의로 초기화하지 않는다.
- 사용을 마쳤을 때 리소스 중단·삭제는 별도로 결정한다. Cloud Run만 중단해도 Cloud SQL·디스크 등 비용이 남을 수 있다. 현재 리소스는 정상 동작하도록 계속 실행 중이다.
