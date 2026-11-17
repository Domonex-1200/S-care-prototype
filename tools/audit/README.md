> 이 디렉터리의 `BusinessAuditProbe*`, `http_audit.py` 및 기존 결과는 **수정 전 감사 이력**입니다. 수정본에서 해당 결함 재현 assertion은 실패하는 것이 정상입니다. 수정 회귀 검사는 기본 서버/Android 테스트에 편입했고, HTTP 검사는 `python tools/audit/http_regression.py --pg-bin 경로`로 실행합니다. 최신 결과는 `fix-*.json`과 [수정 보고서](../../docs/audit-fixes-2026-11-16.ko.md)를 확인하세요.

# 2026-11-16 비즈니스 로직 감사 재현

프로덕션 코드와 기본 빌드 설정은 변경하지 않았습니다. 감사 테스트는 `-I` 옵션으로만 주입됩니다.
이 테스트들은 **현재의 문제 동작을 assertion으로 확인**합니다. 통과는 결함 재현 성공을 뜻하며 정상 동작 판정이 아닙니다.

## 결과

- `baseline-results.json`: 기존 테스트 전체 재실행 결과(서버 268개 중 1개 조건부 제외, Android 590개).
- `reproduction-results.json`: 서버 감사 3개·Android 감사 6개의 재현 결과와 관찰 내용.
- `http-results.json`: 실제 PostgreSQL·로컬 SMTP·HTTP를 통한 추가 확인.
- `integration-results.json`: 네 운동 측정값 저장 및 서버·DB 재시작 복원 확인.
- `source-comparison.json`: 전달했던 소스 ZIP 대비 프로덕션/리소스/migration 321개 파일 변경 없음.

## 실행

프로젝트 루트에서 Java와 Android SDK를 준비한 후 실행합니다. SDK 경로 등은 개발 PC 환경을 사용합니다.

```powershell
cd backend
.\gradlew.bat businessAudit -I ..\tools\audit\backend.init.gradle --no-daemon
cd ..\android
.\gradlew.bat testDebugUnitTest -I ..\tools\audit\android.init.gradle --tests '*BusinessAuditProbeTest' --no-configuration-cache --no-daemon
cd ..
python tools/audit/http_audit.py --pg-bin "C:\Program Files\PostgreSQL\17\bin"
```

Android의 선택 감사 테스트는 `app/build/test-results/testDebugUnitTest` 결과를 덮어씁니다.
기존 전체 테스트를 다시 확인하려면 `-I` 및 `--tests` 옵션을 빼고 실행합니다.
서버 감사는 `backend/build/test-results/businessAudit`에 별도 결과를 생성합니다.

HTTP 검사는 독립 PostgreSQL 클러스터와 로컬 SMTP 수신기를 사용하며 기존 DB와 외부 이메일에는 접근하지 않습니다.
검증용 데이터·로그는 `.build-tools/audit-http`에 남고, 종료 시 테스트 서버와 DB 프로세스는 중지합니다.

전체 판단과 수정 방향은 `docs/audit-2026-11-16.ko.md`를 확인합니다.
