# 갤럭시 S10 사용 피드백 수정

> 후속 화면 수정: 종료 화면 배경·운동 화면 비율·영상 밖 카메라 버튼은 [운동 화면 배치 수정](live-layout-fixes-2026-11-17.ko.md)을 참고한다. 최신 설치 파일은 `dist/S-care-debug-cloud-ui-layout.apk`다. 아래의 639개 테스트는 이번 문서 최초 작성 시점의 결과다.

2026-11-17, 작업 폴더 `C:\dev\s_care`. 사용자 요청에 따라 기존 통합 프로젝트의 Android 앱을 수정했다. 사용자가 기존 APK에서 SMTP·가입·로그인·카메라·프로필 조회를 확인했고, 기종을 갤럭시 S10이라고 알려 주었다. Android 버전은 확인하지 않았다.

## 설치와 사용

1. `dist/S-care-debug-cloud-device-fixes.apk`를 휴대폰으로 옮겨 열고 기존 앱 위에 업데이트한다. 앱을 먼저 삭제할 필요가 없다. 같은 앱 ID와 기존 디버그 서명으로 빌드하므로 업데이트 경로를 사용한다.
2. `마이 → 신체 정보`에서 키·몸무게·성별·생년월일을 저장한다. 생년월일은 `20000101`처럼 숫자 8자리다. 서버에는 기존 계약대로 `2000-01-01`로 전송한다.
3. `마이 → 목표 설정`에서 다음 운동의 기본 반복 횟수·세트 수·플랭크 시간을 정한다. 개별 운동 시작 전에도 기존 목표 화면에서 바꿀 수 있다.
4. `마이 → 앱 설정`에서 음성 코칭을 켜고 `음성 안내 테스트`를 누른다. 미디어 음량을 올린다. 한국어 엔진이 없으면 `한국어 음성 데이터 설정`으로 설치한 뒤 앱을 다시 연다. 앱이 임의로 휴대폰 음량을 올리지는 않는다.
5. 시작 준비 시간은 기본 5초이며 설정에서 3~10초로 바꿀 수 있다. 준비 카운트 음성을 따로 끌 수 있다.
6. 운동 화면의 `전면으로/후면으로`, `카메라 조절`을 사용한다. 조절 창에서는 해당 렌즈가 실제 지원하는 확대·축소와 노출 보정만 활성화한다. 카메라 조절 중에는 운동 측정을 중단하고 창을 닫으면 다시 준비한다.
7. 자세 인식 없음은 빨간 테두리, 인식이 불충분하거나 시작 자세가 맞지 않으면 노란색, 준비 조건 충족은 파란색이다. 파란 상태에서 정해진 시간 동안 새 측정 결과가 계속 들어와야 운동이 시작된다. 준비 도중 조건이 깨지면 시간을 처음부터 센다.
8. 측정 중 필요한 관절을 인식하지 못하면 자동으로 준비 단계로 돌아간다. 이미 인정한 횟수·플랭크 시간은 유지하고, 자세를 다시 맞춰 준비 시간을 채우면 자동 재개한다. 직접 일시정지하거나 앱을 다른 화면으로 보낸 경우에는 `재개`를 눌러야 한다.
9. `AI 코치` 탭에서 저장된 운동 기록을 고른다. 기존 외부 전송 동의·생성 요청·진행 확인·동의 철회 기능을 그대로 사용한다. 생성 중이면 다시 확인할 수 있고, 측정값이 부족한 기록에는 이유를 표시한다.

PC·Android Studio·학교 GPU 서버를 켜 둘 필요는 없다. Cloud Run과 Cloud SQL을 사용하는 기존 앱 연결 주소를 유지한다. 이번 수정 때문에 서버를 다시 배포하거나 DB를 초기화할 필요는 없다. 작업 중 Cloud 리소스를 중지하지 않았다.

## 변경 파일

- `data/settings/WorkoutPreferences.kt`: 기기 내 기본 운동·준비 시간·카메라 설정 저장.
- `presentation/my/ProfileEditState.kt`, `MyProfileViewModel.kt`, `ui/my/{MyScreen,ConnectedMyScreen,ProfileEditScreen,WorkoutSettingsScreen}.kt`: 숫자 생년월일, 신체 정보 저장, 목표·앱 설정 화면.
- `MainActivity.kt`, `presentation/navigation/{ExerciseNavigationViewModel,AppNavigationViewModel}.kt`, `ui/{ScareApp,components/ScareBottomBar,records/AiCoachScreen}.kt`, `presentation/records/RecordsViewModel.kt`: 다음 운동 기본값 및 AI 코치 연결.
- `session/{WorkoutReadiness,WorkoutSessionState,WorkoutSessionController}.kt`, `presentation/exercise/session/{WorkoutSessionRuntime,WorkoutUserEvent}.kt`, `presentation/exercise/plank/{PlankHoldRuntime,PlankSessionState}.kt`, 네 운동 ViewModel과 `ui/exercise/ExerciseApp.kt`: 준비·추적 복구·카메라 변경 경계.
- `camera/{CameraPreview,CameraInterruption,PoseOverlay}.kt`: 전면·후면, 기기 지원 줌·노출, 표시용 미러링과 늦은 콜백 차단.
- `ui/exercise/live/{LiveExerciseDisplay,ExerciseLiveContent,LiveSpeech,SessionSpeechCue,AndroidCoachingSpeechEngine}.kt`: 테두리 상태, 단계별 음성, 미디어 음성 출력, 작은 화면 스크롤.
- `res/values/strings.xml`: 이메일·인증 안내 및 사용자에게 노출되는 개발 용어 정리.
- 관련 JVM·Compose instrumentation 테스트, 현황·결정·사용 문서.

기존 원본 소스는 `.build-tools/device-feedback-baseline-20261117/android-src`에 보관했다. 이 폴더는 Git 메타데이터가 없는 ZIP 기반 작업 폴더이므로 브랜치 생성·커밋·push는 수행하지 않았다.

## 구현 경계와 공통 계약

- Backend HTTP API, DB 스키마, 기존 횟수·각도 판정 Threshold와 점수 공식은 변경하지 않았다. 새 권한·의존성도 추가하지 않았다.
- UI용 `WorkoutReadiness`, 내부 세션의 선택적 `readiness`, 세션 시작 시 `preparationSeconds`, 내부 `CAMERA_CHANGED` 이벤트를 추가했다. API DTO나 저장 요약에 이 정보가 포함되지 않는다. 런타임의 선택적 준비 시간 인자를 지정하지 않으면 기존 즉시 준비 동작을 유지하며, 실제 앱의 네 운동 Factory는 설정값을 지정한다.
- 카메라 프레임·Raw Pose·영상은 서버에 보내지 않는다. 기존 종료 요약·선택된 관절 측정값 전송만 유지한다.
- 전면 카메라의 미리보기와 관절 오버레이는 거울처럼 표시한다. 분석용 PoseFrame 좌표 및 MediaPipe 좌우 관절 이름은 바꾸지 않는다. 각 운동 Analyzer에 미러링 보정을 추가하지 않았다.
- 반복 운동은 기존 필수 관절 추적과 실제 TOP 판정을 시작 준비에 사용한다. 측정 중에는 움직여도 되며, 추적이 끊겼을 때만 자동 준비로 돌아간다. 플랭크는 기존 HOLDING·오류 피드백 조건으로 시간을 인정한다. 카메라 추적 품질 표시가 운동 자세 점수를 뜻하지는 않는다.
- 2초 넘게 새 분석 결과가 없으면 준비 상태와 대기 중 입력을 무효화한다. 준비 완료는 타이머만으로 발생하지 않는다. 오래된 비동기 결과가 이전 구간의 실적을 늘릴 수 없도록 구간 소유권을 유지한다.
- 기기 내 목표·준비 설정은 이 기기에 저장되는 기본값이다. 체중 감량 목표 API나 계정 간 기기 설정 동기화를 새로 정의하지 않았다. 신체 정보는 기존 프로필 API를 통해 서버에 저장된다.

Backend·DB 담당자의 마이그레이션이나 API 변경 대응은 필요 없다. Android 담당자는 새 카메라 이벤트 및 선택적 UI 상태를 함께 가져와야 한다. 이전 문서의 수동 추적 복구·전면 카메라 미지원·AI 코치 비활성 설명은 이 사용자 요청 범위에서 갱신한다.

## 검증

- `:app:testDebugUnitTest`: **639개, 실패 0, 건너뜀 0**. 기존 610개와 새 29개를 포함한다.
- 새 검증: 연속 준비 시간, 준비 조건 이탈·인식 없음·낮은 신뢰도, 오래된 카메라 결과 차단, 세 반복 운동 준비, 실적 유지·자동 복구·수동 일시정지 구분, 플랭크 준비 시간 제외·끊긴 시간 제외, 생년월일과 기존 ISO API 호환, 기본값 적용·실행 중 목표 보존, AI 탭 경계, 단계별 음성 문구.
- `:app:assembleDebug`, `:app:assembleDebugAndroidTest`: 성공. 신체 정보/설정 연결 및 단계별 TTS Compose 테스트를 추가하고 이전 비활성 메뉴 기대값을 수정했다.
- Cloud Run `GET /status/live`: UP 확인. 프로세스 확인이며 SMTP·DB·AI 전체 재검증을 뜻하지 않는다. 이번 작업에서 서버 코드를 바꾸거나 유료 AI 실호출을 반복하지 않았다.
- **실제 휴대폰·에뮬레이터 instrumentation 실행은 하지 않았다.** ADB 연결 기기가 없고 에뮬레이터도 설치되어 있지 않다. 실제 S10 발화·카메라 전환·줌·밝기·전면 오버레이 정렬은 설치 후 확인이 필요하다. 이전 APK에 대한 사용자의 동작 확인과 이번 APK의 검증을 구분한다.

## 남은 확인과 다음 단계

새 APK에서 먼저 음성 테스트 → 1세트 운동 → 화면 밖 이탈/재진입 → 전후면 전환 → AI 코치 기록 선택 순서로 확인한다. 음성이 없으면 미디어 음량·한국어 음성 데이터와 앱 음성 스위치를 확인한다. 지원하지 않는 줌·밝기는 비활성 상태가 정상이다. 전면 오버레이가 기기 화면에서 어긋나면 해당 렌즈와 화면 방향을 기준으로 CameraX viewport를 실기기에서 조정해야 한다.

고급 자세 기준·새 점수 공식·계정 목표 API·영상 저장·추가 Cloud 리소스 생성은 이번 작업 범위가 아니다.
