# 개발 로드맵

최초 기준 2026-11-09, 루틴 1단계 보충 2026-11-11. 구현 증거는 [현재 현황](current-implementation-status.md), 제품 정책은 [R01~R35](routine-requirements.md)를 따른다.
아래 우선순위는 일정/완료 약속이 아니며 구현 완료 표시가 아니다. AI Coach/Premium도 제품 범위에 포함한다.

## P0 — 기존 기능 안정화와 루틴 기반

| 순서 | 작업 | 주 담당 / 선행 조건 | 완료 판단 |
|---|---|---|---|
| 1 | Android 기존 기능 통합 점검 | Android / 현재 main | Auth·My·Records·운동 경계 회귀, 개인정보 로그 검사 |
| 2 | 네 운동 실제 자세 테스트·오류 수정 | Android 분석 담당 | 동작/추적 손실/가림/기기별 재현 근거; threshold 임의 변경 금지 |
| 3 | 카메라 촬영·전신 인식·추적 UI 가이드 | Android Core/UI | 실제 Preview/Overlay와 사용자 안내 일치 |
| 4 | 실시간 피드백·TTS 청취 검증 | Android / 한국어 TTS 기기 | 네 운동 오류, OFF/ON·pause/rest/background·재실행 확인 |
| 5 | 루틴 Domain과 실행 스냅샷 | Android 순수 모델/상태 검증 IMPLEMENTED; 공동 계약·실제 연결은 후속 | 식별자·상태·시간·부분 실적·버전·소유권 단위 테스트, HTTP/E2E는 별도 |
| 6 | 루틴 목록·상세·생성·수정 UI | Android / Domain 합의 | 기본 루틴 복사, 중복 종목 항목, 명시적 미연동 표시 |
| 7 | 실행 상태와 기존 운동 Session 연결 | Android / 5 | 다음 운동 수동 시작·건너뛰기·부분 수행·중도 종료·결과 테스트 |

화면 개발을 위해 가상의 서버 성공/영구 보존을 만들지 않는다. 기존 Session을 루틴 전체 모델로 바꾸거나 네 Analyzer를 generic화하지 않는다.

## P1 — Backend 계약 이후 연결

1. Backend: 기본/개인 루틴 CRUD, 실행 생성·조회·진행 저장 API와 OpenAPI/공통 계약 작성.
2. DB: DBMS 후보 비교·선정 제안, 현재 Entity 분석/ERD, 항목·스냅샷·세트 구조와 무결성·인덱스·Migration 설계.
3. Android: 승인된 루틴 CRUD 및 실행 API 연결. 세트/운동 완료·건너뛰기 체크포인트(R19) 저장을 포함.
4. 공동: 개별 기록의 세트 목표/실적·부분 종료 사유, 날짜별 조회·월간 요약의 요청/응답 합의 후 연동.
5. Android: 홈 이어서 하기(R33) + 서버 실행 권한 검증(R25), 저장된 부분 실적 안내 후 재시작(R11).
6. Backend+DB: 선정된 영속 DB에서 서버 재시작 후 기록 보존, 롤백·unique·동시 요청 검증.

기존 candidate header를 루틴/세트 동기화의 전역 멱등성 프로토콜로 간주하지 않는다.
URL/DTO/ErrorCode, DBMS·테이블·마이그레이션 도구는 공동 승인 전 TBD다.

Android의 자세 측정 JSON 전송은 저장 계약을 합의한 뒤 연결한다. Spring 저장과 학교 AI+ 호출은 Backend 담당 범위다.

## P2 — 내구성·동기화·다중 기기·확장

- Android: 계정별 로컬 미전송 기록·백그라운드 동기화(WorkManager 등), 재실행 재시도(R20~R21).
- 공동: 로그아웃 시 계정별 보관/전송 차단·루틴 일시 중단(R29~R31), 충돌 기록 관리 UI(R26~R28).
- Backend+Android: 동기화 후 권한 이전, 이전 기기 불가 시 명시적 강제 복구, 오래된 요청 차단(R13~R14/R22~R26).
- 공동: AI Coach/Premium 설계 협의 후 구현. 모델·입출력·추천 알고리즘·식단 범위·가격·결제/환불·비용/제한·권한 모두 TBD.
- 최종 성능·안정성·보안 테스트. 배포·HTTPS·Secret·개인정보 보존/삭제 및 탈퇴 계정 접근 검증.

R01~R35는 모두 필수 제품 요구다. P2 배치는 정책 삭제나 선택 기능 전환이 아니며, 내구성/재개/다중 기기 요구를 제공한다고 주장하려면 해당 단계 검증이 먼저다.

## 병렬 개발과 통합 게이트

- 지금 병렬 가능: Android 카메라/실제 자세/TTS 검증, Backend 기존 API 유지·신규 계약 초안, DBMS 비교·기존 Entity/ERD 분석.
- 계약 후 병렬 가능: Android DTO/Repository와 Backend Controller/Service, DB 제약/Migration. 공통 상태/스냅샷/소유권 계약을 먼저 공유한다.
- 계약 대기: 부분 수행 서버 저장, 이어서 하기, 오래된 기기 요청 차단, 자동 재시도와 결과 확정, 서버 월간 통계.
- 통합 게이트: R번호별 단위·API·DB·Android UI 테스트, offline→retry→relaunch, 계정 전환, 기기 이전/강제 복구, 중복/역순/지연 응답.

## 유지할 품질 목표 (검증 결과 아님)

자세 오류→화면 피드백 500ms 이하, 지원 기기 5분 분석 비정상 종료 0회,
비밀번호 평문 저장 0%, 사용자 데이터 앱–서버 HTTPS 통신 100%.
측정 기기·부하·네트워크·표본과 로그 정책을 정하고 결과를 별도로 기록한다.


## 루틴 1단계 이후의 실제 다음 순서

1. [현재 구현 현황](current-implementation-status.md#android)에서 루틴 UI와 목록·상세 조회의 범위를 확인한다. Android의 남은 루틴 작업은 작성·복사·삭제 및 실행 연동이다.
2. 최신 서버 routine/routineexecution 및 Integration/Restart Test를 기준으로 API 공동 검토 후 DTO/Repository 추가.
   startKey/commandId, expectedRevision/authorityVersion, X-Execution-Key 및 TimeReport를 정확히 연결한다.
3. 시작/세트/완료/부분 보고를 기존 Session과 연결하되, 루틴 명령과 standalone Record POST가 중복 저장하지 않도록 경계를 확정한다.
4. UI·카메라·서버 통합은 후속 작업에서 함께 검증한다. Domain 단위 테스트만으로 R01~R35 전체 구현 완료를 선언하지 않는다.

기존 P1의 Backend 구현 계획 중 routine CRUD/실행/진행, 기록 상세/통계와 DB profile 코드는 main 8867bb3에 존재한다.
계획 표는 선행 관계를 유지하되, 새로 같은 API를 만들기 전에 실제 코드와 공동 승인 상태를 다시 확인한다.
목표 초과 완료 세트 허용의 서버/Android 차이와 루틴 저장 소유권은 [구현 현황](current-implementation-status.md)의 보충을 따른다.
