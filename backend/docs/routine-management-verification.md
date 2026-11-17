# 루틴 관리 구현·검증 보고서

계약 상태: **PROPOSED / 공동 검토용 구현**. 사용자 제공 Master Prompt의 P0-2다. [API·요청/응답·DB·Android 인계](routine-management.md)를 함께 확인한다. 이번 작업은 P0-3 실행 API나 운영 기본 콘텐츠의 완료를 뜻하지 않는다.

## 구현·변경 파일

모든 경로는 backend/ 기준이다.

| 파일 | 역할 |
| --- | --- |
| src/main/java/com/scare/backend/domain/routine/RoutineController.java | 템플릿 목록/상세/복사, 개인 생성/목록/상세/PUT/DELETE |
| src/main/java/com/scare/backend/domain/routine/RoutineService.java | JWT 사용자·소유권, 잠금·revision, 복사·논리 삭제 트랜잭션 |
| src/main/java/com/scare/backend/domain/routine/RoutineInput.java | 이름·개수·목표·null/0·overflow·기존 항목 identity 검증 |
| src/main/java/com/scare/backend/domain/routine/RoutineEntity.java | 개인 루틴·출처·revision·논리 삭제 |
| src/main/java/com/scare/backend/domain/routine/RoutineTemplateEntity.java | 공개 템플릿 원본, 제품 콘텐츠 자동 삽입 없음 |
| src/main/java/com/scare/backend/domain/routine/RoutineItem.java | 공통 목표/항목 값과 복사 시 신규 ID |
| src/main/java/com/scare/backend/domain/routine/RoutineRepository.java | 본인·미삭제 조회 |
| src/main/java/com/scare/backend/domain/routine/RoutineTemplateRepository.java | 공개 템플릿 조회 |
| src/main/java/com/scare/backend/domain/routine/RoutineDeletionGuard.java | 미래 실행 기반 삭제 제한의 트랜잭션 연결 지점 |
| src/main/java/com/scare/backend/domain/routine/dto/RoutineWriteRequest.java | 전체 교체 요청·목표 |
| src/main/java/com/scare/backend/domain/routine/dto/RoutineResponse.java | 개인 루틴·안정적 항목 ID·순서·출처·시각 |
| src/main/java/com/scare/backend/domain/routine/dto/RoutineTemplateResponse.java | 템플릿 DTO |
| src/main/java/com/scare/backend/domain/routine/dto/RoutineCopyRequest.java | 복사 이름·원본 revision |
| src/main/java/com/scare/backend/domain/routine/dto/RoutinePage.java | 기존 형식을 재사용한 페이지 DTO |
| src/test/java/com/scare/backend/domain/routine/RoutineManagementIntegrationTests.java | HTTP/Security/JPA·권한·목표·수정/삭제 경합·복사·롤백 |
| src/test/java/com/scare/backend/domain/routine/RoutineManagementRestartTests.java | 기본 콘텐츠 자동 삽입 없음·파일 H2 재개방·생산 guard 부재 확인 |
| build.gradle.kts | 기존 dbMappingTest 선택 대상에 루틴 통합 테스트 추가, 의존성/프로필 변경 없음 |
| docs/routine-management.md | 계약안·예시·실행 안내·DB/Android 인계·완료 경계 |
| docs/routine-management-verification.md | 이 보고서·검증·PR 초안 |

기존 Auth/User/ExerciseRecord 소스·Android 소스·Security 설정은 변경하지 않았다. 기본 템플릿 원본과 개인 복사본은 별도 테이블 및 항목 ID다. 같은 종목을 여러 항목으로 유지한다. 삭제는 원본 정의를 남기며 ExerciseRecord와 cascade 관계를 만들지 않았다.

## 실행·검증

환경: WSL/Linux JDK21, 저장소 Gradle Wrapper, 일반 test의 h2 프로필. 기존 Gradle 캐시·테스트 JVM 권한을 사용한다.

```bash
env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew test --tests '*RoutineManagement*' --console=plain
env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew build --console=plain
env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew build --rerun-tasks --console=plain
```

초기 테스트 컴파일에서 wildcard import의 MediaType/Role 이름 충돌이 발생했다. JUnit·Spring annotation을 명시적 import로 바꾼 뒤 대상 통합 테스트 11개가 통과했다. 이후 템플릿 원본 변경 격리와 재개방 테스트를 추가하여 전체 빌드를 다시 실행했다.

커밋 직전 최종 결과(`--rerun-tasks`): **BUILD SUCCESSFUL**, exit 0, 2m40s. 7 actionable tasks 모두 executed이며 test는 실제 실행됐다. XML 직접 집계 **24 suites / 197 tests / failures 0 / errors 0 / skipped 0**. 신규 통합 12개와 재개방 1개가 포함된다. 기존 Auth/User/ExerciseRecord 회귀·JAR 생성도 통과했다. 이후 수정은 문서뿐이며 실행 코드/테스트 변경은 없다. 앞선 전체 빌드도 2m28s에 성공했다.

신규 suite timestamp: 통합 `2026-11-09T17:55:45.687Z`, 재개방 `2026-11-09T17:55:53.863Z`(KST 2026-11-10). XML은 build/test-results/test/, HTML은 build/reports/tests/test/index.html이다. 기존 DTO 테스트의 deprecated API 안내와 JVM CDS 안내가 있었으며 테스트 실패는 없다. git diff --check와 신규 파일 공백·문서 링크 검증도 통과했다.

| 항목 | 검증 범위·한계 |
| --- | --- |
| 미인증·타인 CRUD | 8개 route의 JWT 필요, 타인 상세/수정/삭제 404·목록 격리 |
| 목표·입력 제한 | 이름·공백·제어 문자·항목 개수·null 항목·종목별 목표·0/음수·overflow·외부/중복 ID·페이지 범위 |
| 중복 종목·순서 | 같은 SQUAT도 별도 ID, 전체 교체 시 유지/추가/제거/순서·목표 수정 |
| 복사 격리 | 원본·개인 복사본·다른 복사본의 독립 ID/값, 개인 수정·삭제가 원본에 영향 없음 |
| 템플릿 변경 | 별도 트랜잭션의 test-only import로 원본 목표·revision 변경 후 기존 복사본 불변·신규 복사본만 반영 |
| 수정 충돌 | 실제 두 스레드의 같은 revision PUT에 200/409, 오래된 DELETE 409 |
| 수정 대 삭제 | 동일 revision 경합에 하나만 성공, 반대편은409/404 |
| 논리 삭제·과거 기록 | 루틴/항목 원본 행 보존·일반 조회 제외, 실제 기존 개별 ExerciseRecord 상세 불변. 루틴에 연결된 실행/기록의 이력 보존 테스트는 아직 아님 |
| 실행 삭제 가드 | test-only provider가 같은 트랜잭션에서 차단, revision/내용 불변. production 실행 조회는 없음 |
| 트랜잭션 rollback | 실제 flush 뒤 외부 트랜잭션 rollback으로 생성·수정·삭제 복원 |
| 재개방 | 같은 JVM에서 Spring context/EMF/풀 종료 후 임시 파일 H2를 새 context로 재개방. 템플릿·복사본·논리 삭제 유지. 기본 부팅 시 demo 템플릿·production 실행 guard가 없음을 확인 |
| 기존 회귀 | 전체 build로 기존 Auth/User/ExerciseRecord 상세·통계·저장 수명주기 확인 |

미실행: MySQL/PostgreSQL 접속·migration·DB 제약/잠금·다중 서버·실제 서버/DB 프로세스 재시작, Android 빌드·Emulator/Device E2E. 외부 검증 대상 추가를 실제 외부 DB 성공으로 계산하지 않는다. 파일 H2 검증을 기본 H2 인메모리의 종료 후 보존 보장으로 해석하지 않는다.

## 미완료 의존성·다음 단계

- **DB:** routines/routine_items/routine_templates/routine_template_items 4개 신규 테이블·FK·unique·인덱스 migration 필요. DBMS/버전·migration 도구는 DB 담당자 제안 후 팀 결정. 외부 validate 프로필에는 검토 스키마가 선행되어야 한다.
- **실행/P0-3:** 실제 활성/재개 대기 조회 guard provider, 삭제/실행 시작의 동일 사용자 잠금·경합 검증, 실행 스냅샷 저장, 과거 실행과 연결된 기록의 보존 검증이 남아 있다. R16~R18 전체 완료로 표시하지 않는다.
- **템플릿:** 승인된 제품 콘텐츠·목표·공개 정책 및 import 준비. 테스트 fixture는 제품 추천이 아니며 기본 서버에 삽입하지 않는다.
- **Android:** DTO/Api/Repository·화면과 revision 충돌 처리, item ID/배열 순서 유지, 기존 단일 운동 목표 연결. 생성/복사 POST는 재시도 멱등성을 제공하지 않으므로 응답 유실 시 무조건 재POST하는 정책은 적용하지 않는다.
- **계약:** 신규 endpoint·DTO·제한·오류명을 공동 검토한다. 기존 docs/api-contract.md를 FIXED로 바꾸지 않았다.
- **요구사항:** 개인 CRUD·복사 등 Backend 구현과 로컬 검증, 제품 전체·운영 영속성·R01~R35/P0-3/P1/P2의 완료 여부를 분리한다. 원본 우선순위를 재분류하지 않는다.

## PR 초안

제목: `feat: 기본 템플릿 및 사용자 운동 루틴 관리 구현`

본문:

```markdown
## 변경 내용

- 기본 템플릿 목록·상세·개인 복사 API와 개인 루틴 CRUD 추가
- 안정적 항목 ID로 같은 종목의 반복 배치·추가·제거·순서 변경과 종목별 목표 지원
- JWT 소유권, 입력 제한, expectedRevision 및 DB 잠금으로 수정 충돌 처리
- 템플릿/복사본 격리, 루틴 논리 삭제, 향후 실행 삭제 제한 guard 연결점 추가

## 검증

- Java21: bash ./gradlew build --rerun-tasks --console=plain 성공
- 24 suites / 197 tests, 실패·오류·스킵 0 (신규 루틴 검증 13개)
- 권한·목표·복사 격리·동시 수정/삭제·rollback·파일 H2 재개방·기존 API 회귀
- 실DB 및 Android E2E 미실행

## 영향 범위

- 기존 Auth/User/ExerciseRecord와 Android 호출 유지
- 신규 API는 공동 검토안, FIXED 승인 완료 아님
- DB 신규 4개 테이블·migration 필요

## 남은 문제

- 승인된 기본 루틴 콘텐츠와 DB import
- 실제 활성/재개 대기 실행 삭제 제한·실행 스냅샷·과거 연결 이력 검증
- 선정 DB migration·잠금/재시작 보존 및 Android 연동
```

## Git 상태

구현 완료 당시 브랜치 `feat/jaehui-routine-management`, 기준 HEAD `4091111`, 관련 파일 19개(기존 build.gradle.kts 수정 1개, 신규 18개)가 미커밋 상태였다. 기존 변경 삭제·reset/restore/stash 없음.

후속 사용자 요청에 따라 최종 코드 검토·전체 회귀 테스트 재실행 후 이 19개 파일만 스테이징·커밋·일반 push한다. 커밋 메시지는 `feat: 기본 템플릿 및 사용자 운동 루틴 관리 구현`이다. `.env`·실제 비밀값·빌드 산출물과 저장소 밖 `D:\docs` 인수인계 파일은 포함하지 않는다. PR 생성·병합은 사용자가 직접 수행한다. 최종 커밋 해시와 push 결과는 Git 및 후속 완료 보고를 기준으로 확인한다.
