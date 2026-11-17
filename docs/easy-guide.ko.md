# S-care 쉬운 사용 설명서

**앱만 쓸 때는 1번, 서버를 쉬게 할 때는 3번, 코드를 고칠 때는 4번을 보세요.**

## 1. 휴대폰에서 사용하기

1. [설치 파일](https://github.com/Domonex-1200/S-care-prototype/releases/tag/v0.1.0)에서 `S-care.apk`를 받습니다. GitHub 로그인이 필요합니다.
2. 휴대폰에서 파일을 열고 설치합니다. 기존 앱이 있으면 삭제하지 말고 업데이트합니다.
3. 가입하거나 기존 계정으로 로그인합니다. 카메라 권한을 허용합니다.
4. 운동을 고르고 목표를 정합니다. 몸과 필요한 관절이 보이게 휴대폰을 고정합니다.
5. 파란 테두리가 유지되고 준비 시간이 지나면 측정이 시작됩니다. 기본 준비 시간은 5초입니다.
6. 운동을 마친 뒤 기록을 확인합니다. `AI 코치`에서 기록을 고르고 동의하면 피드백을 요청할 수 있습니다.

빨간 테두리는 사람을 찾지 못한 상태, 노란색은 인식이나 시작 자세가 부족한 상태입니다. 인식이 끊기면 자동으로 준비를 다시 합니다. 직접 일시정지한 경우에는 `재개`를 눌러야 합니다.

### 내 설정은 어디에 저장되나요?

| 내용 | 저장되는 곳 |
|---|---|
| 신체 정보·운동 기록·AI 피드백 | 서버 DB. 신체 정보는 저장 버튼을 누릅니다. |
| 기본 운동 목표·준비 시간·음성·카메라 방향 | 휴대폰. 앱을 다시 켜도 유지됩니다. |
| 카메라 줌·밝기 | 현재 카메라 화면에만 적용됩니다. |

기기 설정은 다른 휴대폰으로 자동 복사되지 않습니다. 기본 목표 변경은 다음 운동부터 적용됩니다.

소리가 없으면 `마이 → 앱 설정 → 음성 안내 테스트`를 누르고 **미디어 음량·음성 스위치·한국어 음성 데이터**를 확인하세요.

## 2. 서버와 DB는 뭔가요?

- **앱:** 휴대폰에서 카메라를 보고 운동을 셉니다.
- **서버:** 로그인·메일·기록 저장·AI 요청을 처리합니다. Google Cloud Run에 있습니다.
- **DB:** 회원과 운동 기록을 보관합니다. Google Cloud SQL의 PostgreSQL입니다.

PC를 꺼도 Cloud 서버는 계속 켜져 있습니다. GitHub는 **코드를 보관하는 곳**이고 앱 서버를 대신하지 않습니다.

## 3. Cloud 서버 끄고 다시 켜기

[Google Cloud 콘솔](https://console.cloud.google.com/home/dashboard?project=scare-prototype-261117)에 본인 계정으로 로그인하고 위쪽의 **Cloud Shell 활성화**를 누릅니다. 아래 명령은 그 창에 한 줄씩 붙여 넣습니다. 각 명령이 끝난 뒤 다음 줄을 실행하세요.

**끄기: 서버 먼저 → DB 나중에.** 작업 중인 운동과 AI 요청을 마친 뒤 실행합니다.

```bash
gcloud run services update scare-api --project=scare-prototype-261117 --region=asia-northeast3 --scaling=0
gcloud sql instances patch scare-postgres --project=scare-prototype-261117 --activation-policy=NEVER
```

**켜기: DB 먼저 → 서버 나중에.** 준비하는 데 시간이 걸릴 수 있습니다.

```bash
gcloud sql instances patch scare-postgres --project=scare-prototype-261117 --activation-policy=ALWAYS
gcloud run services update scare-api --project=scare-prototype-261117 --region=asia-northeast3 --scaling=auto --min=1 --max=1 --no-cpu-throttling
```

[서버 응답 확인](https://scare-api-jjdndxbkmq-du.a.run.app/status/live)에서 `UP`가 나오면 서버가 응답하는 상태입니다. 메일·DB·AI까지 모두 검사한 결과는 아닙니다.

중지하면 앱의 로그인·조회·저장이 안 됩니다. 기록은 지워지지 않습니다. 중지 중에도 저장 공간 등 일부 비용은 남을 수 있습니다. `최소 인스턴스 0`만 설정하면 요청에 다시 켜질 수 있으므로 위 중지 명령을 사용합니다. 근거: [Cloud Run 중지](https://docs.cloud.google.com/run/docs/configuring/services/manual-scaling), [Cloud SQL 중지·시작](https://docs.cloud.google.com/sql/docs/postgres/start-stop-restart-instance).

이 문서를 정리하면서 서버를 끄거나 DB를 삭제하지 않았습니다.

## 4. 코드를 고치고 앱 다시 만들기

현재 PC의 프로젝트 폴더는 `C:\dev\s_care`입니다. 새 PC에서는 먼저 소스를 받습니다.

```powershell
git clone https://github.com/Domonex-1200/S-care-prototype.git
cd S-care-prototype
```

Android Studio에서 `android` 폴더를 엽니다. **Android SDK 37, Gradle JVM Java 25** 설정을 확인합니다. 서버를 직접 실행할 때 쓰는 Java는 21입니다. 설치 방법은 [Android 개발 안내](development-guidelines.md#android-환경-및-실행)를 참고하세요.

준비가 되면 프로젝트 폴더의 PowerShell에서 실행합니다.

```powershell
.\tools\build-cloud-apk.ps1 -BaseUrl https://scare-api-jjdndxbkmq-du.a.run.app
```

결과는 `dist\S-care-debug-cloud.apk`입니다. 휴대폰에 업데이트하면 앱 수정이 반영됩니다. 기존 앱을 업데이트하려면 이전과 같은 서명이 필요합니다. 새 PC에서 만든 APK는 서명이 달라 설치가 거절될 수 있으므로, 당장은 이 PC에서 만들거나 제공한 설치 파일을 사용하세요.

| 고친 부분 | 반영 방법 |
|---|---|
| 앱 화면·운동 분석 | 테스트 → APK 만들기 → 휴대폰에 설치 |
| 서버 코드 | 서버 테스트 → Cloud 재배포 |
| DB 구조 | 새 변경 기록 작성 → 테스트 → 재배포 |
| 설명서 | Git에 저장하면 끝 |

서버 재배포와 새 PC 설정은 [개발자 상세 안내](developer-usage-guide.ko.md), [Cloud 배포 안내](gcp-deployment.ko.md)를 참고하세요. **처음부터 배포 도구를 다시 실행할 필요는 없습니다.**

## 5. 인터넷 서버 대신 PC에서 개발하고 싶다면

Docker Desktop을 켜고 프로젝트 폴더의 PowerShell에서 실행합니다.

```powershell
.\tools\initialize-local.ps1
docker compose up -d --build
```

PC에 DB·개발용 메일함·서버가 켜집니다. 메일은 실제 Gmail 대신 [개발용 메일함](http://localhost:8025)에 도착합니다. 에뮬레이터 연결 주소는 `http://10.0.2.2:8080`이며 이 주소로 APK를 별도로 빌드해야 합니다. Cloud용 APK와 로컬 DB는 서로 다른 환경입니다.

로컬 환경을 쉬게 할 때는 `docker compose stop`, 다시 켤 때는 `docker compose start`입니다. **`docker compose down -v`는 DB 기록을 지울 수 있으니 일상 중지에 쓰지 마세요.** Docker 전체 실행은 이 PC에서 아직 검증하지 않았습니다. [로컬 상세 안내](integration-guide.ko.md).

## 6. 다음 작업을 Git에 저장하기

새 기능은 작업 브랜치에서 고칩니다. 이번 `main`은 1차 완성본 보관 기준입니다.

```bash
git switch main
git pull
git switch -c fix/수정내용
# 파일 수정 후 테스트
git add .
git commit -m "수정 내용"
git push -u origin HEAD
```

그다음 GitHub에서 Pull Request를 만들어 확인 후 `main`에 합칩니다. `.env`, `.env.smtp`, 비밀번호, API 키, 개인 로그인 파일, 실제 회원 DB는 올리지 않습니다.

소스만 다시 받아서는 개인 설정과 DB 데이터까지 복구되지 않습니다. Cloud 비밀값은 Secret Manager에, Cloud DB 백업은 Cloud SQL에 있습니다. 이 PC의 개인 설정은 `.env`와 `.env.smtp`에 따로 보관합니다.
