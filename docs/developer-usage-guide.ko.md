# S-care 개발자 종합 사용 가이드

기준: 2026-11-17 / 작업 폴더 `C:\dev\s_care` / Windows PowerShell.

갤럭시 S10에서 제보한 메뉴·생년월일·음성·카메라 기능의 최신 변경과 앱 설치 후 확인 순서는 [기기 사용 피드백 수정](device-feedback-fixes-2026-11-17.ko.md)을 참고한다.

**이미 배포한 앱을 사용할 때는 휴대폰 앱과 인터넷만 있으면 된다. PC, Android Studio, Docker, 터미널, Google Cloud 콘솔을 계속 켜 두지 않아도 된다.** Cloud Run 서버와 Cloud SQL DB는 Google Cloud에서 따로 실행된다.

이 문서는 사용 방법이다. 문서를 작성하면서 실제 서버나 DB를 중지하지 않았다.

## 1. 현재 구성과 실행에 필요한 것

| 구성 | 실행 위치 | 역할 | 언제 필요한가 |
|---|---|---|---|
| Android 앱 | 휴대폰 / 에뮬레이터 | 카메라·자세 분석·운동 화면·기록 조회 | 앱을 사용할 때 |
| Spring Boot | Cloud Run 또는 개발 PC | 인증·기록 API·AI 요청 | 앱의 서버 기능을 사용할 때 |
| PostgreSQL | Cloud SQL 또는 개발 PC | 회원·기록·동의·피드백 보관 | 서버 실행 중 |
| Gmail SMTP | Google 메일 서버 | 가입 인증 메일 발송 | 실제 이메일 인증을 요청할 때 |
| Mailpit | 로컬 Docker | 개발용 인증 메일 수신함 | 로컬 기본 개발 시 |
| Tigris API | 외부 API | 동의한 측정값으로 GPT 코칭 생성 | AI 피드백을 요청할 때 |
| Android Studio | 개발 PC | 코드 수정·앱 빌드·디버깅 | 앱을 개발할 때 |
| Docker Desktop | 개발 PC | 로컬 DB·Mailpit·서버 컨테이너 | 로컬 Docker 개발 시 |
| gcloud CLI | 개발 PC / Cloud Shell | 배포·시작·중지·로그 조회 | Cloud를 관리할 때 |

학교 GPU 서버, JupyterHub, OpenStack을 켜 둘 필요는 없다. 현재 앱의 실시간 자세 분석은 Android 내부에서 수행하고 서버가 Tigris 게이트웨이를 직접 호출한다.

| 실제 Cloud 설정 | 값 |
|---|---|
| 프로젝트 ID | `scare-prototype-261117` |
| 리전 | `asia-northeast3` |
| Cloud Run 서비스 | `scare-api` |
| Cloud SQL 인스턴스 | `scare-postgres` |
| DB 이름 / 사용자 | `scare_db` / `scare_app` |
| API 주소 | `https://scare-api-jjdndxbkmq-du.a.run.app` |
| 프로세스 상태 | `https://scare-api-jjdndxbkmq-du.a.run.app/status/live` |
| Cloud 앱 설치 파일 | `C:\dev\s_care\dist\S-care-debug-cloud.apk` |

## 2. 배포된 앱만 사용하기

1. 휴대폰에 `dist/S-care-debug-cloud.apk`를 설치한다. 개인 테스트용 debug APK이며 Google Play 배포 파일은 아니다.
2. 앱에서 새로 회원가입하고 이메일 인증·로그인을 진행한다.
3. 운동을 수행하고 종료한 뒤 기록 상세를 확인한다.
4. AI 피드백 외부 전송에 동의하고 피드백을 요청한다.
5. 앱을 종료했다가 다시 로그인해 기록을 확인한다.

Cloud DB와 로컬 DB는 별개다. 로컬에서 만든 회원·기록을 Cloud DB로 자동 이전하지 않았다. 배포 검증에 사용한 Gmail +별칭 계정은 테스트 전용이다. 본인의 일반 이메일 주소로 새 앱 계정을 만들면 된다.

서버 주소의 `/`는 웹 앱 홈 화면이 아니다. 브라우저에서는 `/status/live`로 상태를 확인하고 회원 기능은 Android 앱으로 사용한다. Cloud에서는 Swagger/OpenAPI를 비활성화했다.

## 3. Cloud 관리용 PowerShell 준비

새 PowerShell 창을 열 때마다 아래 설정을 먼저 실행한다. 현재 PC의 공식 CLI와 이 프로젝트 전용 로그인 정보를 사용한다.

```powershell
Set-Location C:\dev\s_care
$env:CLOUDSDK_CONFIG = 'C:\dev\s_care\.build-tools\gcloud-config'
$env:PATH = 'C:\dev\s_care\.build-tools\google-cloud\google-cloud-sdk\bin;' + $env:PATH
$env:CLOUDSDK_CORE_DISABLE_USAGE_REPORTING = 'true'

gcloud auth list --filter=status:ACTIVE
```

로그인이 없거나 만료되면 `gcloud auth login`을 실행하고 프로젝트를 만든 본인 Google 계정으로 로그인한다. Cloud Shell에서는 gcloud가 이미 설치되어 있으므로 위 PC 전용 경로 설정을 하지 않고 같은 리소스 명령을 사용할 수 있다.

명령마다 `--project`를 지정하므로 다른 프로젝트의 전역 기본 설정을 바꾸지 않는다. 아래 중지·시작 명령은 소스코드를 다시 빌드하거나 데이터를 삭제하는 명령이 아니다.

### 상태 확인

```powershell
Invoke-RestMethod 'https://scare-api-jjdndxbkmq-du.a.run.app/status/live'

gcloud run services describe scare-api --project=scare-prototype-261117 --region=asia-northeast3 --format='json(status.url,status.latestReadyRevisionName,status.conditions)'

gcloud sql instances describe scare-postgres --project=scare-prototype-261117 --format='json(state,settings.activationPolicy)'
```

`status: UP`는 웹 프로세스 응답을 의미한다. DB·Gmail·Tigris까지 항상 정상이라는 종합 검사는 아니다. Cloud Run의 Ready 상태도 인스턴스를 수동으로 0개로 둔 상태를 완전히 설명하지 않으므로, 중지 여부는 콘솔의 Scaling 설정도 함께 확인한다.

## 4. Cloud 서버와 DB 중지하기

앱을 쓰지 않는 동안 서비스를 쉬게 하려면 **API 서버를 먼저 중지하고 DB를 나중에 중지**한다. 진행 중인 AI 요청이 있으면 완료 후 중지하는 편이 좋다.

```powershell
# 1) API 서버: 수동 인스턴스 수를 0으로 설정하여 서비스 중지
gcloud run services update scare-api --project=scare-prototype-261117 --region=asia-northeast3 --scaling=0

# 2) DB: 접속 요청이 와도 자동으로 켜지지 않도록 중지
gcloud sql instances patch scare-postgres --project=scare-prototype-261117 --activation-policy=NEVER
```

이때 앱의 로그인·기록 조회·저장·새 AI 피드백 기능은 사용할 수 없다. Cloud Run이 중지되면 상태 URL도 정상 응답하지 않을 수 있다. DB 데이터와 Secret Manager의 비밀값은 보존된다. 미완료 AI 작업은 재개 시 DB 작업 상태·lease 정책에 따라 복구 또는 재시도될 수 있다.

**Cloud Run의 `--min=0`만 설정하는 것은 완전한 중지가 아니다.** 자동 확장 모드에서는 요청이 들어오면 다시 실행될 수 있다. 서비스 중지는 공식 수동 확장 방식인 `--scaling=0`을 사용한다. [Cloud Run 공식 중지 안내](https://docs.cloud.google.com/run/docs/configuring/services/manual-scaling).

Cloud SQL을 중지하면 인스턴스 실행 요금은 중단되지만 저장소·IP 등 비용은 남을 수 있다. 이미지 저장소·백업 등의 별도 비용도 고려한다. 중지를 비용 완전 0원으로 해석하지 않는다. [Cloud SQL 공식 중지 안내](https://docs.cloud.google.com/sql/docs/postgres/start-stop-restart-instance).

### 콘솔에서 중지하기

1. [Cloud Run](https://console.cloud.google.com/run?project=scare-prototype-261117) → `scare-api` → Scaling → Manual scaling → 인스턴스 `0` → 변경 적용.
2. [Cloud SQL](https://console.cloud.google.com/sql/instances?project=scare-prototype-261117) → `scare-postgres` → 중지.

PC나 브라우저를 닫는 것, gcloud에서 로그아웃하는 것, 로컬 Docker를 중지하는 것은 Cloud 서버 중지가 아니다.

## 5. Cloud 서버와 DB 다시 시작하기

**DB를 먼저 시작하고 API 서버를 나중에 시작**한다. 앱을 매번 다시 설치하거나 소스를 다시 배포할 필요는 없다.

```powershell
# 1) DB 시작: 명령이 완료될 때까지 기다림
gcloud sql instances patch scare-postgres --project=scare-prototype-261117 --activation-policy=ALWAYS

# 2) API 서버: 원래의 자동 확장·상시 CPU·최소 1개 설정 복원
gcloud run services update scare-api --project=scare-prototype-261117 --region=asia-northeast3 --scaling=auto --min=1 --max=1 --no-cpu-throttling

# 3) 서버 기동 후 확인
Invoke-RestMethod 'https://scare-api-jjdndxbkmq-du.a.run.app/status/live'
```

DB·서버 기동에는 시간이 걸릴 수 있다. 바로 응답하지 않으면 콘솔에서 기동 상태를 확인하고 잠시 후 상태 URL을 다시 확인한다. 정상 응답 후 앱을 사용한다. 원래 서버는 AI 백그라운드 작업을 실행하므로, 운영 중에는 최소 1개와 CPU 상시 할당을 유지한다.

중지 상태에서 `deploy-local.ps1 -Execute`만 실행하면 자동으로 모든 중지 설정이 해제된다고 보장할 수 없다. 재배포 전에는 위 시작 순서로 DB와 서버를 먼저 복구한다.

## 6. 로컬에서 전체 개발 환경 실행하기

### 필요한 준비

- Docker Desktop이 설치·실행되어 있고 Linux 컨테이너를 사용할 수 있어야 한다. [Windows 설치 안내](https://docs.docker.com/desktop/setup/install/windows-install/).
- Android를 개발할 때는 Android Studio와 SDK가 필요하다.
- 현재 Android 설정은 Gradle JVM Java 25, compile/target SDK 37 계열이다. `android/gradle/gradle-daemon-jvm.properties`와 Android Studio의 Gradle JDK 설정을 확인한다. 이 PC의 SDK·Gradle 캐시는 `.build-tools`에 준비되어 있다.
- Docker로 서버까지 빌드하면 서버용 Java는 컨테이너에서 사용한다. PC에서 Gradle 서버를 직접 실행하려면 Java 21이 필요하다.
- Android 프로젝트의 Gradle JVM 기준은 **Java 25**, 컴파일 SDK는 **37**이다. 서버의 Java 21과 구분한다.

현재 PC에서는 Docker CLI가 확인되지 않았으며 Docker Compose 전체 실행은 검증하지 않았다. 앞서 검증한 실제 PostgreSQL/SMTP 통합은 격리된 네이티브 실행, 실제 배포는 Cloud Build/Cloud Run 방식이었다. Docker 방식은 Docker Desktop 준비 후 사용한다.

### 처음 또는 코드 변경 후 실행

```powershell
Set-Location C:\dev\s_care
.\tools\initialize-local.ps1
docker compose up -d --build
docker compose ps
```

초기화는 `.env`가 없을 때만 새 값을 만든다. 이미 설정한 `.env`는 유지한다. 기존 파일을 지우고 다시 초기화하지 않는다.

| 로컬 주소 | 용도 |
|---|---|
| `http://localhost:8080/status/live` | 서버 프로세스 상태 |
| `http://localhost:8080/swagger-ui/index.html` | 로컬 API 문서 |
| `http://localhost:8025` | Mailpit 수신함: 앱 가입 코드 확인 |
| `127.0.0.1:5432` | 로컬 PostgreSQL |

로컬 DB는 `scare_db`, 사용자는 `scare_user`다. 기본 프로필은 `postgresql,mailpit-demo`라서 인증 메일이 실제 Gmail 대신 Mailpit에 도착한다. `.env.smtp`를 만들어 두었다고 로컬 기본 실행이 자동으로 Gmail로 바뀌지는 않는다.

### 평소 실행·중지·재실행

```powershell
# 평소 시작: 없는 컨테이너는 만들고 기존 컨테이너는 시작
docker compose up -d

# 로컬 서비스 일시 중지
docker compose stop

# 위 stop으로 중지한 기존 컨테이너 다시 시작
docker compose start

# 서버 코드 변경 후 서버만 다시 빌드하여 반영
docker compose up -d --build backend

# 최근 서버 로그
docker compose logs --tail=100 backend
```

컨테이너까지 정리하려면 `docker compose down`을 사용할 수 있다. 현재 구성의 PostgreSQL은 named volume이라 기본 `down` 이후에도 남으며 `up -d`로 다시 시작한다. **`down -v`나 DB 볼륨 삭제는 데이터를 지우므로 일상 중지에 사용하지 않는다.** [Docker 공식 설명](https://docs.docker.com/reference/cli/docker/compose/down/).

Docker Desktop의 데이터 초기화나 named volume 삭제도 DB를 지울 수 있다. 소스 ZIP은 DB 백업이 아니다. Mailpit의 개발용 인증 메일 수신함과 PostgreSQL 영속 기록은 보존 조건이 다르다.

## 7. 백엔드를 IntelliJ / Gradle로 직접 실행하기

중단점으로 서버를 디버깅할 때 사용한다. DB와 Mailpit만 Docker에서 실행하고 서버는 PC에서 실행한다.

```powershell
Set-Location C:\dev\s_care
docker compose stop backend
docker compose up -d postgres mailpit
$env:GRADLE_USER_HOME = 'C:\dev\s_care\.build-tools\gradle'
.\tools\run-backend.ps1
```

서버가 실행되는 동안 이 터미널을 유지한다. 중지는 해당 터미널에서 `Ctrl+C`다. DB/Mailpit까지 쉬려면 별도 터미널에서 `docker compose stop postgres mailpit`을 실행한다. Docker backend와 직접 실행한 서버를 동시에 켜면 8080 포트가 겹칠 수 있다.

IntelliJ에서 직접 실행하면 `.env`가 자동으로 읽히지 않는다. Spring Boot Run Configuration의 환경변수에 DB·JWT·프로필 값을 지정해야 한다. 현재 스크립트는 `.env`를 읽어 준다. 이 스크립트도 `.env.smtp`를 자동으로 합치지는 않는다.

## 8. Android에서 어느 서버로 연결할지 정하기

서버 주소는 현재 APK 빌드 시 정한다. 실행 중 앱 설정에서 임의로 바꾸는 기능은 없다. 주소를 바꾸면 다시 빌드·설치한다.

| 사용 상황 | 빌드 주소 | 먼저 실행할 것 |
|---|---|---|
| 배포된 서버 사용 | `https://scare-api-jjdndxbkmq-du.a.run.app` | Cloud SQL + Cloud Run |
| Android Studio 에뮬레이터 → PC 서버 | `http://10.0.2.2:8080` | PC DB + 메일 + 백엔드 |
| USB 휴대폰 → PC 서버 | `http://127.0.0.1:8080` | PC DB + 메일 + 백엔드 + adb reverse |

### Cloud 주소로 앱 다시 빌드

```powershell
Set-Location C:\dev\s_care
.\tools\build-cloud-apk.ps1 -BaseUrl https://scare-api-jjdndxbkmq-du.a.run.app
```

결과: `dist\S-care-debug-cloud.apk`. 이 스크립트는 서버 상태를 먼저 확인하고 Android 테스트·APK 빌드를 실행한다.

### 에뮬레이터에서 로컬 서버 사용

```powershell
Set-Location C:\dev\s_care
$env:ANDROID_HOME = 'C:\dev\s_care\.build-tools\android-sdk'
$env:GRADLE_USER_HOME = 'C:\dev\s_care\.build-tools\gradle'
Set-Location .\android
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug -PSCARE_BACKEND_BASE_URL=http://10.0.2.2:8080
```

결과: `C:\dev\s_care\android\app\build\outputs\apk\debug\app-debug.apk`. Android Studio Run으로 실행하려면 같은 `SCARE_BACKEND_BASE_URL` Gradle 설정을 적용한다. 예를 들어 `android/gradle.properties`에 `SCARE_BACKEND_BASE_URL=http://10.0.2.2:8080`을 지정할 수 있다. 공유 파일로 변경할 때는 팀원이 같은 주소를 사용해야 하는지 먼저 확인한다.

### USB 휴대폰에서 로컬 서버 사용

휴대폰의 개발자 옵션·USB 디버깅을 직접 켜고 PC 연결을 승인한다. 프로젝트 루트에서 다음처럼 설정한다.

```powershell
Set-Location C:\dev\s_care
& .\.build-tools\android-sdk\platform-tools\adb.exe devices
& .\.build-tools\android-sdk\platform-tools\adb.exe reverse tcp:8080 tcp:8080

$env:ANDROID_HOME = 'C:\dev\s_care\.build-tools\android-sdk'
$env:GRADLE_USER_HOME = 'C:\dev\s_care\.build-tools\gradle'
Set-Location .\android
.\gradlew.bat :app:assembleDebug -PSCARE_BACKEND_BASE_URL=http://127.0.0.1:8080
```

USB 재연결·재부팅 후에는 reverse 설정을 다시 확인한다. 여러 기기가 있으면 Android Studio에서 대상 기기를 선택하거나 adb의 `-s` 옵션을 사용한다.

현재 Docker 포트는 PC의 `127.0.0.1`에만 공개한다. 휴대폰을 Wi-Fi에 연결하고 PC IP만 입력하는 방식은 현재 구성 그대로는 동작하지 않는다. 시제품 테스트는 Cloud 주소 또는 USB reverse를 사용한다.

## 9. 코드를 수정한 뒤 반영하는 방법

| 수정한 것 | 반영 방법 |
|---|---|
| Android UI·운동 분석·화면 흐름 | 테스트 → APK 빌드 → 휴대폰에 새 APK 설치 |
| 백엔드 Java·서버 설정 | 서버 테스트 → Cloud 재배포 |
| DB 스키마 | 새 Flyway 마이그레이션 작성 → 테스트 → 서버 재배포 |
| 서버 주소 | Android 주소 설정 변경 → APK 재빌드·설치 |
| Tigris/SMTP 비밀값 | Secret Manager 새 버전 추가 → 재배포하여 숫자 버전 갱신 |

백엔드 변경 시:

```powershell
Set-Location C:\dev\s_care
$env:GRADLE_USER_HOME = 'C:\dev\s_care\.build-tools\gradle'
Set-Location .\backend
.\gradlew.bat test bootJar --no-daemon --console=plain

Set-Location C:\dev\s_care
.\tools\gcp\deploy-local.ps1 -Project scare-prototype-261117
# 위 명령은 계획만 출력. 실제 반영은 다음 명령.
.\tools\gcp\deploy-local.ps1 -Project scare-prototype-261117 -Execute
```

Cloud Build가 서버 이미지를 새로 빌드하고 Cloud Run에 배포한다. 로컬 파일 수정이나 로컬 JAR 빌드만으로 Cloud 서버가 바뀌지는 않는다. 재시작도 코드 반영과 별개다. 중지했던 Cloud 환경이라면 5절의 시작 순서를 먼저 수행한다.

Android만 변경했다면 API 계약도 바뀌는 경우를 제외하고 서버 재배포는 필요하지 않다. 서버 주소가 같으면 서버 재배포만을 이유로 APK를 다시 만들 필요도 없다. 소스 ZIP에는 `.build-tools`가 없으므로 다른 PC에서는 JDK·SDK·Docker·gcloud와 비밀값을 별도로 준비해야 한다.

DB는 `database/migrations`의 Flyway V1~V4를 사용한다. 적용한 파일을 고치면 checksum 문제가 생길 수 있으므로 다음 변경은 새 `V5__...sql` 파일로 추가한다. `ddl-auto=create` 같은 스키마 재생성 설정을 Cloud에 적용하지 않는다. 큰 변경 전에는 Cloud SQL 백업과 이전 서버의 스키마 호환성을 확인한다.

## 10. Gmail·AI·설정 파일 관리

| 파일/서비스 | 담긴 내용 | 범위 |
|---|---|---|
| `.env` | 로컬 DB/JWT/Tigris 설정 | 로컬 실행 및 배포 입력 |
| `.env.smtp` | Gmail SMTP 계정과 앱 비밀번호 | Cloud 배포 입력 |
| Secret Manager | Cloud DB/JWT/Tigris/SMTP 비밀값 | 실제 Cloud 서버 |
| `.build-tools/gcloud-config` | 본인 CLI 로그인 정보 | 이 PC의 Cloud 관리 |
| `.build-tools/cloud-verification` | 합성 검증 계정·토큰 | 배포 검증 전용 |

Cloud의 DB 비밀번호/JWT 키와 로컬 `.env` 값은 서로 별도다. 비밀 설정 파일이나 `.build-tools`를 소스 저장소·공유 ZIP에 넣지 않는다. 배포된 앱에는 Tigris/Gmail 비밀번호가 들어 있지 않는다.

**로컬 `.env`나 `.env.smtp`를 수정하는 것만으로 이미 만들어진 Cloud secret이 자동 교체되지는 않는다.** 배포 스크립트는 기존 활성 secret 버전을 재사용한다. 의도적인 키 교체는 [Secret Manager](https://console.cloud.google.com/security/secret-manager?project=scare-prototype-261117)에서 해당 secret의 새 버전을 추가한 뒤 재배포한다. 서버는 숫자 버전을 고정하므로 새 버전 추가 후 재배포도 필요하다.

DB 비밀번호는 실제 DB 사용자 비밀번호와 맞아야 하므로 secret만 임의로 바꾸지 않는다. JWT 키 변경은 기존 로그인 토큰에 영향을 준다. 일상 실행·중지 때문에 키를 새로 만들 필요는 없다.

Gmail 앱 비밀번호를 바꿀 때는 새 값을 로컬 설정에 저장하고 `scare-smtp-password`의 새 버전도 반영한다. 일반 Google 계정 비밀번호를 SMTP 비밀번호로 사용하지 않는다. Gmail/Cloud 콘솔 창을 계속 열어 둘 필요는 없다.

AI는 실제 키·모델 `gpt-6-sol`·사용자 외부 전송 동의·지원 측정 데이터가 필요하다. 로컬 실행에서도 실제 키와 동의로 피드백을 요청하면 Tigris 크레딧을 사용한다. 메일 개발용 Mailpit과 AI 실제 호출 여부는 별개다.

### 로컬 Docker에서도 실제 Gmail을 사용할 때만

기본 Mailpit 개발과 구분해, 별도 PowerShell 창에서 다음처럼 두 환경 파일을 지정한다.

```powershell
Set-Location C:\dev\s_care
$env:SPRING_PROFILES_ACTIVE = 'postgresql,smtp'
docker compose --env-file .env --env-file .env.smtp up -d --build
```

메일이 실제 외부 수신함으로 전송된다. 기본 Mailpit으로 돌아갈 때는 아래처럼 프로필을 되돌린다.

```powershell
$env:SPRING_PROFILES_ACTIVE = 'postgresql,mailpit-demo'
docker compose up -d
```

이 실제 Gmail + Docker 실행 조합은 현재 PC에서 실행 검증하지 않았다. 다중 `--env-file`과 셸 환경변수 우선순위는 [Compose 공식 설명](https://docs.docker.com/compose/how-tos/environment-variables/variable-interpolation/)을 따른다.

## 11. 로그·문제 해결·비용 확인

Cloud에서는 [Cloud Run](https://console.cloud.google.com/run?project=scare-prototype-261117) → `scare-api` → 로그를 먼저 확인한다. DB 연결 문제는 [Cloud SQL](https://console.cloud.google.com/sql/instances?project=scare-prototype-261117)의 상태와 작업 내역을 확인한다.

```powershell
# 3절의 Cloud CLI 준비 후 실행
gcloud logging read 'resource.type=cloud_run_revision AND resource.labels.service_name=scare-api AND severity>=ERROR' --project=scare-prototype-261117 --freshness=1h --limit=20 --format=json

# 로컬 서버 로그
docker compose logs --tail=100 backend
```

| 증상 | 우선 확인 |
|---|---|
| Cloud 앱에서 연결 실패 | Cloud Run 수동 0개 여부 → Cloud SQL 중지 여부 → 상태 URL |
| 로컬 8080 포트 충돌 | Docker backend와 Gradle/IntelliJ 서버 중복 실행 여부 |
| 로컬 가입 메일이 Gmail에 없음 | 기본 Mailpit이면 `localhost:8025`에서 확인 |
| 실제 Gmail 메일 발송 실패 | SMTP 앱 비밀번호·Secret 버전·메일 공급자 상태·발신 제한 |
| 인증 코드 실패/재전송 429 | 가장 최근 코드, 유효시간 5분, 재전송 대기 기본 60초 |
| AI가 완료되지 않음 | 사용자 동의·측정 데이터·Tigris 키/권한/크레딧·서버 로그 |
| 상태 URL은 UP인데 다른 기능 실패 | 상태 경로는 DB/외부 서비스 종합 검사 경로가 아님 |
| APK가 다른 서버로 연결됨 | APK 빌드 시 주소와 설치한 파일 확인 |
| gcloud 명령을 찾을 수 없음 | 3절의 CLI 경로 설정 또는 Cloud Shell 사용 |
| 재배포 후 Flyway 오류 | 적용한 V1~V4 수정 여부·새 마이그레이션·DB 상태 확인 |

현재 구동은 상시 서버와 DB를 사용한다. 실제 사용액·남은 무료 크레딧은 [결제](https://console.cloud.google.com/billing?project=scare-prototype-261117)에서 확인한다. 예산 알림은 원하는 금액으로 별도 설정하며, 알림이 자동으로 서비스를 끄지는 않는다. 장기 약정·유료 계정 전환은 이번 작업에서 수행하지 않았다.

## 12. 개발 검증과 작업 종료 순서

일상적인 백엔드 수정은 `backend`의 `gradlew test bootJar`, Android 수정은 `android`의 `:app:testDebugUnitTest :app:assembleDebug`로 확인한다. 서버 회귀 테스트의 H2와 실제 운영 PostgreSQL은 구분한다. 스키마·SQL·저장 방식을 바꾸면 별도의 격리된 PostgreSQL 검증도 수행한다.

배포 스크립트의 오프라인 안전 검증은 다음과 같다.

```powershell
Set-Location C:\dev\s_care
python -m unittest discover -s tools/gcp -p test_deploy.py -v
```

실제 Tigris 검증 스크립트는 실제 호출·크레딧 사용을 동반하므로 모든 빌드에서 자동으로 반복하는 절차로 사용하지 않는다. 현재 Cloud의 실제 이메일·DB·GPT·서버 교체 보존 검증은 [실제 배포 결과](gcp-live-report-2026-11-17.ko.md)에 기록되어 있다. 실제 휴대폰의 카메라·운동 화면 전체 검증은 남아 있다.

| 오늘 작업한 방식 | 종료할 때 |
|---|---|
| Cloud 앱 사용만 함 | 앱·PC 종료 가능. Cloud 운영은 계속됨 |
| Cloud도 쉬게 할 예정 | API 수동 0개 → DB NEVER |
| 로컬 Docker 전체 개발 | `docker compose stop` |
| 로컬 Gradle/IntelliJ 개발 | 서버 `Ctrl+C`/IDE 중지 → 로컬 DB/Mailpit 중지 |
| Android 앱만 수정 | 테스트·빌드·설치 후 IDE/에뮬레이터 종료 |

현재 작업 폴더는 ZIP에서 통합한 프로젝트로 `.git`이 없다. 브랜치·커밋 이력이 자동으로 생긴 상태는 아니며, 추후 저장소를 연결할 때 `.env`·`.env.smtp`·CLI 로그인 정보·사용자 DB를 올리지 않도록 기존 `.gitignore`를 유지한다.
