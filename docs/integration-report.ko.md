# S-care 통합 결과 및 검증

검증일: 2026-11-16, Asia/Seoul. 작업 폴더: `C:\dev\s_care`.
원본 Desktop ZIP 세 개는 수정하지 않았습니다. Git 메타데이터가 없는 ZIP 기반 작업이며 커밋·푸시·배포는 수행하지 않았습니다.

## 변경 범위

| 기준 소스 | 적용 내용 |
| --- | --- |
| main | Android 분석기·임계값·카메라·음성·운동 세션·루틴·기록 화면을 기준으로 보존 |
| feature-postgresql-team-migrations | PostgreSQL 구성, 원본 Flyway V1/V2, 백엔드 측정 검증·자세 평가 모듈 |
| feature-smtp-email-verification | SMTP 인터페이스, Mailpit, 인증 코드 수명·재발송 대기·일회 사용·가입 처리 |
| 통합 보완 | 메인의 상세 각도를 실제 저장 요청에 포함하고 서버 상세 응답·Android 복원 연결 |

PostgreSQL 브랜치의 Android 변경분을 전체 적용하면 메인의 측정 수집·관절 상세·루틴 API 코드가 일부 삭제됩니다.
이 회귀를 피하기 위해 해당 Android 파일은 메인 기준으로 유지했습니다.

새 기본 실행 프로필은 `postgresql,mailpit-demo`입니다. PostgreSQL을 사용할 때 Flyway가 마이그레이션을 적용하고
Hibernate는 스키마를 검사합니다. H2 회귀 테스트는 계속 `h2` 프로필을 강제합니다.
DB 연결 실패 시 임시 DB로 전환하지 않습니다. 실제 SMTP 계정을 사용할 `smtp` 프로필도 추가했습니다.

메인에는 측정 JSON을 만드는 코드가 있었지만 기록 HTTP 요청에 포함되지 않았습니다.
`sessionDetails`와 `poseMeasurements`를 추가해 목표·세트·반복별 각도·플랭크 각도 범위를 저장·복원합니다.
과거 API와 데이터는 추가 필드 없이도 읽습니다. 목록 응답에는 큰 각도 JSON을 생략하고 상세 조회에서 받습니다.
저장 시각을 DB의 마이크로초 정밀도에 맞춰 최초 응답과 재조회 시각이 달라지는 문제도 수정했습니다.

원본 PostgreSQL V1/V2 SQL은 바이트 단위로 변경하지 않았습니다. 소스에 실사용 SMTP 자격 증명은 넣지 않았습니다.
영상·프레임·원본 랜드마크 시퀀스를 서버에 보내지 않는 원칙을 유지했습니다.

## 자동 검증 결과

| 검증 | 결과 |
| --- | --- |
| 서버 `test bootJar` | 총 268개: 267개 통과, 1개 조건부 건너뜀, 실패 0 |
| Android `testDebugUnitTest` | 590개 통과, 실패 0 |
| Android `assembleDebug` | 에뮬레이터 URL·USB 실기기 URL 각각 APK 생성 성공 |
| Android `assembleDebugAndroidTest` | 기기 테스트용 APK 컴파일·패키징 성공. 기기에서 실행하지 않음 |
| 원본 migration | V1/V2 모두 원본과 동일한 바이트 확인 |
| Docker Compose `config --quiet` | 로컬 Mailpit·실제 SMTP 두 구성 모두 검증 통과. 컨테이너 실행은 미검증 |
| 소스 ZIP | 모델 파일·두 Gradle wrapper 포함, 로컬 DB·캐시·개인 설정·비밀정보 제외 |

서버에서 건너뛴 1개는 특정 외부 DB URL과 환경변수가 필요한 기존 `PostgresqlValidationTests`입니다.
실제 PostgreSQL 검증은 아래 독립 테스트로 수행했습니다.

## 실제 PostgreSQL·SMTP·재시작 검증

`backend/scripts/verify_integrated.py`를 Java 21과 PostgreSQL 17.12의 Windows 바이너리로 실행했습니다.
각 실행은 새로운 격리 DB 클러스터를 만들며 기존 사용자 DB에는 접속하지 않습니다.

1. 빈 PostgreSQL DB에서 Flyway V1/V2 적용, Hibernate `validate` 성공.
2. 실제 SMTP 프로토콜로 로컬 캡처 서버에 인증 메일 수신.
3. 재발송 대기(429), 인증 코드 일회 사용, 회원가입·로그인 성공.
4. 스쿼트 2세트 24회 및 반복별 각도를 HTTP API로 저장.
5. 동일 후보 중복 요청은 같은 기록 ID 반환, 변경된 각도는 409 거부.
6. 다른 계정 조회 404, 미인증 조회 401, 허용 범위 밖 각도 400 확인.
7. 런지·푸시업 반복별 각도와 플랭크 유지 시간·각도 범위 저장.
8. **서버 프로세스와 PostgreSQL 프로세스를 모두 종료·재시작**한 뒤 네 운동의 전체 상세 데이터 동일성 확인.
9. 기존 JWT 사용, 기존 계정 재로그인, 저장 후보 재시도, Flyway 이력 중복 미생성 확인.
10. 인증 코드가 서버 로그에 출력되지 않음을 확인.

실행 결과 JSON: `dist/integration-verification.json`.
재현 명령과 환경 설정은 [실행 안내](integration-guide.ko.md), API 추가 필드는 [저장 계약](integrated-record-contract.md)에 있습니다.

## 확인하지 못한 항목과 남은 설정

- Docker Compose의 컨테이너 빌드·기동은 Docker 데몬이 없어 실행하지 않았습니다. 호스트의 실제 PostgreSQL·서버로 기능을 검증했습니다.
- Android 카메라, MediaPipe 정확도, 음성 코칭, 터치 화면 흐름은 실제 기기/에뮬레이터에서 실행하지 않았습니다.
- 실제 외부 수신함으로 발송하지 않았습니다. 메일 제공업체의 SMTP 계정·발신 주소를 설정한 후 최종 발송 확인이 필요합니다.
- 서버 시험 채점은 원본의 기본 비활성 상태를 유지했습니다. 스크린샷의 시험 점수를 운영 점수로 확정하거나 AI 문장을 생성하지 않았습니다.
- H2가 이미 종료되어 소실된 데이터와 이전에 서버로 전송되지 않았던 관절 각도는 복구·소급 생성할 수 없습니다.
- 원본의 메모리 로그인 세션은 유지했습니다. 앱 완전 종료 후 다시 로그인하면 DB에 저장한 기록은 조회됩니다.

## 전달 파일

- `dist/S-care-integrated.zip`: 빌드 가능한 통합 소스. 소스 ZIP에는 개발 PC의 SDK·DB·캐시가 포함되지 않습니다.
- `dist/S-care-debug-emulator.apk`: `http://10.0.2.2:8080` 서버를 사용하는 디버그 앱.
- `dist/S-care-debug-usb.apk`: `http://127.0.0.1:8080` 서버를 사용하는 디버그 앱. USB 연결 및 `adb reverse` 필요.
- `dist/S-care-backend.jar`: Java 21 실행용 서버 JAR. DB·JWT·메일 환경변수를 지정해야 합니다.
- `dist/test-results-summary.json`, `dist/integration-verification.json`: 검증 요약.

디버그 APK는 개발 테스트용이며 서비스 배포용 서명 APK가 아닙니다. 실행 방법은 [실행 안내](integration-guide.ko.md)를 확인합니다.
