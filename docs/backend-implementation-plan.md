# Backend 개발 계획 — 초안

작성일: 2026-11-09. 조사 브랜치 `docs/backend-gap-analysis`, HEAD 및 fetch 후 origin/main `98ef4adc384a5ad1f37b558f39337fc670e06132`.
**PROPOSED / 공동 검토 초안**. 이번 작업은 조사·설계 문서까지이며 아래 PR 생성·기능 구현·DB 설정 변경을 실행하지 않았다. 일정/승인 완료 약속이 아니다.

근거: [차이 분석과 R01~R35 표](backend-gap-analysis.md), [API·DTO 후보](backend-api-proposal.md), [공식 로드맵](development-roadmap.md), [제품 정책](routine-requirements.md). D번호는 차이 분석의 미결정 항목이다. 원본 Master의 기존 인증 보존·기록 확장 요구를 유지하고, 현재 요청에 따라 루틴·영속 DB·동기화 설계를 보충했다.

## 1. 계획 원칙과 현재 출발점

Auth/User/Security/기본 record CRUD/후보 중복 방지를 다시 만들지 않는다. 현재 테스트의 로컬 H2 성공과 운영 검증을 분리한다. Backend는 분석/영상 전송을 맡지 않으며 Android가 확정한 요약·세트 실적만 수신한다. DTO와 Entity를 분리하고 현재 Controller→Service→Repository 구조를 유지한다.

DBMS는 DB 담당자가 비교·제안하고 팀이 최종 선정한다. 공통 JPA를 우선하고 두 driver와 연결 profile을 분리 준비하는 방향으로 검토한다. Controller/Service/Entity를 DB별 복제하지 않는다. 두 DB 연결 준비·연결 smoke·선정 DB 지원 검증 완료는 각각 별도 상태로 보고한다. 두 DB 운영 지원 모두를 이번 단계 필수 범위로 잡지 않는다. 새 의존성·migration 도구·DB 설정은 별도 검토 후 후속 PR에서만 변경한다.

## 2. 우선순위와 의존성

아래 P0/P1/P2는 공식 로드맵의 기반→연결→내구성 순서를 구체화한 제안이다. P2에 둔 정책도 필수 요구이며, 부분 구현 시 해당 요구 완료로 광고하지 않는다. 실행 권한/세대·원자성 설계는 P0에서 먼저 합의해야 하며 P2에 처음 생각하는 문제가 아니다.

| 우선순위 | 범위 | 선행 조건 | 완료 증거 |
|---|---|---|---|
| P0 | 기존 API 회귀 유지, 현황/계약 동기화 검토 | 현재 main | 현재 DTO·소유권·중복 방지 회귀 결과, 승인 상태 보존 |
| P0 | 기록 상세·날짜·루틴·상태·동기화 공통 계약 | D01~D08 Android/Backend, D09 DB 참여 | 선택안·미결정·호환성·오류·JSON fixture를 공동 리뷰 |
| P0 | DB 비교·ERD·연결 준비 설계 | 현재 Entity 분석, DB 담당 | 두 DB 차이 표·키/제약·driver/profile 계획, 최종 선택은 팀 |
| P1 | 세트/목표/종료 사유 기록 확장, 날짜·달력·월간 API | 상세 계약·집계 기준 승인 | 과거 기록 호환·null/0·경계·부분 집계 테스트 |
| P1 | 기본/개인 루틴 CRUD·스냅샷·실행·checkpoint | 상태/키/권한/원자성 계약 | R01~R19/R34~R35 단위·통합 검증, 새 정책만큼 구현 상태 표시 |
| P1 | 선정 DB 연결·migration·재시작 보존 | DBMS/버전/도구·ERD 확정 | 기존 데이터 upgrade·재시작·unique/rollback/동시성 실DB 결과 |
| P2 | 내구 큐·백그라운드/재실행·로그아웃·기기 전환 | P0 동기화 계약 + P1 서버 기반·영속 DB | R20~R33 및 기기/계정/복구 통합 검증 |
| P2 | 운영 메일·Secret/HTTPS·안정성, Weekly 등 | 별도 정책·실데이터 준비 | 실제 운영 환경 측정. AWS/AI Coach/결제는 별도 요청·설계 |

```mermaid
flowchart TD
  A[기존 API 회귀와 현황 확인] --> B[공통 계약 리뷰]
  C[DB 비교와 기존 Entity 분석] --> B
  B --> D[기록 상세와 날짜 집계]
  B --> E[루틴 CRUD와 실행 스냅샷]
  C --> F[팀 DB 선정과 migration 결정]
  F --> G[선정 DB 영속성 검증]
  E --> H[명령 체크포인트와 부분 종결]
  H --> I[중단 재개와 단일 활성 실행]
  I --> J[내구 큐와 계정별 동기화]
  J --> K[정상 이전과 강제 복구]
  G --> K
  D --> L[Android 기록 연동 검증]
  K --> M[R01부터 R35까지 통합 검증]
  L --> M
```

## 3. 검증 가능한 PR 단위

각 PR은 제안 단위이며 지금 생성하지 않는다. 공통 계약은 기능 구현 PR보다 먼저 독립 리뷰한다. Android와 DB 변경은 담당자 PR로 연결하고, 백엔드 구현 PR이 관련 없는 영역까지 수정하지 않는다. `PR-N`은 문서의 작업 식별자이며 GitHub PR 번호가 아니다.

| ID / 우선순위 | 범위·담당 | 선행 의존성 | 검증·완료 조건 |
|---|---|---|---|
| PR-0 / P0 | 기존 API 회귀 보강 검토·Backend | 현재 main, 새 정책 결정 불필요 | Auth/User/Record 기존 fixture와 테스트 유지. 확인된 결함/검증 누락에 한해 회귀 추가, 동작·규칙을 새 테스트로 몰래 확정하지 않음 |
| PR-1A / P0 | 기록 상세·날짜 계약 문서 / Android+Backend | D01~D05 | 필수/nullable/단위/필터 경계/집계 coverage/과거 DTO/저장 취소와 late request 의미 리뷰. 공식 계약 승격 범위 명시 |
| PR-1B / P0 | 루틴·실행·기기 권한 계약 문서 / Android+Backend+DB | R01~R35, D02/D05~D09 | ID/스냅샷/상태/command/receipt/revision/세대/시간/오류/전환 동기화 완료 기준·원자성 합의 |
| PR-2 / P0 | DB 후보 비교·논리 ERD / DB 주도·Backend 협업 | 현재 Entity, PR-1B 개념 | MySQL/PostgreSQL 버전별 JSON/ID/collation/제약/잠금/migration 차이·테스트 제안. DB 확정은 팀 기록 |
| PR-3 / P1 | 두 DB 연결 준비 / DB+Backend | driver/profile 변경 검토, PR-2 | 기존 H2 실행 유지, 각 driver/URL/dialect/secret 환경변수 분리, 설정 충돌 없음. 연결 실행한 DB만 smoke 통과로 보고. 운영 양쪽 지원 완료로 표시 금지 |
| PR-4 / P1 | 선정 DB baseline·migration·보존 / DB+Backend | 팀 DBMS/버전/도구 결정, PR-2/3 | 기존 users/refresh/email/records 생성·upgrade·재시작 보존, UTC/null/JSON round-trip, owner/candidate 제약·rollback·동시성. 파괴 변경 없이 백업/실패 복구 절차 |
| PR-5 / P1 | 개별 기록 sessionDetails 확장 / Backend | PR-1A 상세 schema·이식성 설계 | 과거 payload 읽기, 선택 확장 저장, 실제 세트·부분 사유·PLANK ms·합계 일치. 기존 candidate 불변 규칙. 실DB 보장은 PR-4 결과 필요 |
| PR-6 / P1 | 날짜 필터·달력·월간 집계 / Backend | PR-1A 날짜/집계, 세트 집계는 PR-5 | timezone·DST·월말·자정·윤년·빈 달·타인 격리·과거 미수집 null·부분/0실적·루틴 중복 집계. index/query는 DB 협업 |
| PR-7 / P1 | 기본/개인 루틴 CRUD·복사 / Backend | PR-1B/2, 콘텐츠 합의 | 원본 수정 금지·복사 격리·동일 종목 중복·owner·수정 revision·삭제 조건. 실행 전 스냅샷 관계와 FK 보존 설계 포함 |
| PR-8 / P1 | 실행 생성·조회·불변 스냅샷·활성 슬롯 / Backend | PR-7, PR-1B 권한/동시성, PR-4 영속 게이트 | 시작 online, 같은 startKey 1실행, 동시 서로 다른 시작 1승자, pause도 슬롯 점유, 수정은 다음 실행만 반영. 삭제-시작 경합·이력 보존. 실행 credential/세대 쓰기 가드를 처음부터 포함 |
| PR-9 / P1 | 세트 명령·항목 종결·개별 기록 연결 / Backend | PR-5/8, PR-1B 멱등/부분 schema | R03~05/R10/R15/R19/R34~35, receipt+세트+항목+record 원자성, 중복·역순·동시·유실, 미시작 record 없음·skip/partial 진행률만. stale 세대 가드 |
| PR-10 / P1~P2 | 중단·재개·중도 종료·시간 / Backend | PR-8/9, D05/06, Android 부분 캡처 합의 | R04/R11/R25/R30~32, 세트 중간 자동 복원 없음, 새 attempt와 기존 실적 관계, 중단 시간 제외, 중단 무기한/삭제 차단 |
| PR-11 / P2 | 개별 저장 후보 조회·최종 종결 / Backend | PR-1A D04 확정, PR-4 | 취소 대 저장 경합의 단일 결과, 종결 뒤 late 요청 차단, 이전 unknown 결과 재조회, 새 attempt/후보 규칙. 기존 POST 경계도 함께 검증해야 함 |
| PR-A / P1~P2 | Android DTO/루틴 Session 연결 / Android | PR-1A/1B, 서버 PR-5~10 계약별 | 기존 정상 완료 보존, 부분 Plank/반복 Outcome 합의·수동 다음 운동·홈 이어서·서버 확정/로컬 미전송 구분. 기존 Session duration 유지 |
| PR-B / P2 | 계정별 내구 큐·재실행·백그라운드 동기화 / Android | PR-A, 서버 명령 결과/권한/시간 계약 | 프로세스 kill→재시작, offline→online 순서 보존, 로그아웃 보관·타 계정 접근/전송 차단, token 변경과 사용자 변경 구분, 실패/취소 중 불명확 보존 |
| PR-12 / P2 | 정상 handoff·강제 복구 서버 / Backend | PR-8~10, PR-B, PR-4, D07/08 | 기존 기기 생성 동결·큐 drain·ack proof, 기존 기기 불가 강제 복구 확인, 새 세대와 모든 쓰기 원자 차단, 복구 대 늦은 저장 경합 |
| PR-C / P2 | 기기 전환·충돌 관리 UI / Android | PR-12, PR-B | R13/R22~29, 이전 기기 충돌 로컬 보관·사용자 삭제·기록 관리 영역, 자동 병합·자동 폐기 없음 |
| PR-13 / P2 | 공동 통합 검증·상태 문서 갱신 | 위 필요한 PR 통합 | R01~R35별 API/DB/앱 증거·장애 재현, 원격 HTTPS E2E·재시작·다중 기기. IMPLEMENTED와 VERIFIED 분리 |

PR-7의 삭제 정책은 PR-8 실행 구현과 연결된다. 아직 실행 생성이 없는 단계에서는 삭제 기본 동작만 검증하고, 활성/재개 삭제 차단 완료는 PR-8 경합 검증까지 기다린다. PR-8~10을 H2로 먼저 개발할 수는 있지만 제품 수준 진행 저장·재개 제공 완료는 PR-4 영속성 검증 후에만 보고한다.

## 4. Backend가 독립적으로 진행할 수 있는 범위

이번 문서 조사 이후 별도 구현 요청이 있을 때, 기존 API fixture/회귀 유지·확인된 버그 분석·누락된 소유권/멱등성 사례 검토는 새로운 DB/API 결정 없이 시작할 수 있다. 이미 통과한 109개를 같은 구현을 복제하는 테스트로 늘리지 않는다. 신규 회귀는 실제 미검증 경계(예: null feedback 대 빈 배열/순서의 후보 동등성, 다양한 원본 HTTP 입력)를 기존 코드·문서 의미 내에서 확인한다.

동시에 할 수 있는 설계 작업은 후보 JSON fixture, 명령 순서·경합 시나리오, 기존 Entity ERD, DB 매핑 위험 목록 작성이다. 실제 수행/승인하지 않은 새 status·필드·잠금·취소 정책을 테스트로 선점하지 않는다. 신규 날짜 기능도 날짜 기준만 합의되면 루틴 전체 구현을 기다릴 필요는 없다. 세트 집계는 세트 상세 수집·미수집 의미 합의가 추가로 필요하다.

## 5. 결정을 기다려야 하는 범위

| 작업 | 필요한 결정 | 대기 중 가능한 일 |
|---|---|---|
| 날짜 조회·집계 | D01 날짜 귀속/timezone/범위/부분·0실적/이중 집계 | 기존 page/size 회귀, query/index 후보 조사 |
| 기록 상세·루틴 부분 실적 | D02/D03/D05 세트·목표·종료 사유·Plank 부분 데이터 | 현재 Outcome/Mapper 대응표·과거 payload fixture |
| 최종 미저장·취소 | D04 close 범위·tombstone·늦은 요청·기존 API opt-in | 기존 stable candidate 재시도 유지, UNKNOWN 보존 |
| 실행·재시작·기기 전환 | D05~D08 attempt/상태/시간/authority/revision/동기화 완료 | 상태 전이·동시성 시나리오 설계 |
| DB별 DDL·선정 DB 운영 검증 | D09 DBMS/버전/키/LOB·JSON/제약/migration | 공통 JPA 경계·이식성 표·환경변수 설계 |

## 6. Android 담당자 확인 항목

| 질문 | 이유·영향 | 관련 정책 |
|---|---|---|
| 부분 세트·부분 PLANK accepted hold를 어느 모델에서 동결하며 종료 원인을 어떻게 전달하는가? | PlankSessionOutcome은 현재 정상 완료만 표현. RECORD_DISCARDED와 루틴 부분 보존을 같은 상태로 처리 불가 | R04/R11/R35, D02/D05 |
| 중단 후 재시작한 동일 항목의 이전 실적·새 목표·달성 판단은 어떻게 결합하는가? | attempt와 item을 구분하지 않으면 목표·완료 세트를 중복 계산 | R11/R19/R34/R35 |
| 단독 항목 실행은 일반 운동으로 저장하는가, 실행 snapshot/활성 슬롯을 만드는가? | R01 두 실행 경로와 이력 연결·동시 활성 제약 영향 | R01/R05/R14 |
| 계정 ID/큐/토큰 복원·자동 refresh 및 재인증 후 미전송 후보 연결은 어떻게 할 것인가? | 현재 토큰 fingerprint 변경만으로도 AuthContextChanged. 토큰 교체와 계정 변경을 구분해야 내구 큐를 같은 사용자로 재전송 가능 | R20/R21/R25/R29 |
| 로그아웃 시 미전송 중단 이벤트는 어떻게 내구 보관하고 다음 로그인 전 전송을 막는가? | 서버 연결 실패가 로그아웃을 영구 차단하면 R30 위반. 현재 canLogout 제한과 별도 통합 설계 | R29~R31 |
| 앱 강제 종료·offline 중단 시 활성 구간을 어느 주기로 저장하고 재실행 때 어떻게 검증하는가? | 서버가 실제 앱 종료 시각을 실시간 관측하지 못함. 단일 Session duration 정책 유지 | R11/R31 |
| 정상 전환에서 기존 기기의 신규 명령 생성 동결·큐 drain·최종 ack를 확인할 수 있는가? | 서버 lastUpdated만으로 미동기화 없음 보장 불가 | R13/R22 |
| 새 세대 거절 시 UNKNOWN/409와 별도로 충돌을 어떤 화면·저장소에 유지하는가? | 자동 삭제·새 candidate 우회 금지, 사용자 삭제·계정 격리 | R26~R29 |
| Calendar timezone은 기기 이동 시 재해석할지, 운동 당시 zone/계정 zone을 쓸지? | 현재 RecordsViewModel은 기기 ZoneId로 전체 페이지 집계. 서버 날짜 필터와 맞춰야 함 | D01 |
| 월간 횟수·세트 coverage·진행률/달성률의 미수집 및 부분 표시 방식은? | 현재 없는 세트/분석값을 만들지 않는 UI 유지 | R34/R35, D01/D02 |

이 항목은 담당자에게 전달할 확인 목록이며 외부 메시지를 발송하지 않았다. Auth/Refresh/Logout 구현 존재를 이유로 공동 API 승인 완료라고 보고하지 않는다.

## 7. DB 담당자 확인 항목

| 결정·조사 | 제안 방향과 검증 |
|---|---|
| DBMS/버전·운영 범위 | MySQL/PostgreSQL 비교 후 팀 선정. 양쪽 driver/profile 준비와 양쪽 운영 지원을 분리 |
| 기존 payload LOB 보존·native JSON 여부 | 공통 String payload 유지 / 정규화 세트+불변 JSON 혼합 후보. Hibernate 실제 DDL·driver round-trip·UTF-8·null/배열·과거 payload 읽기 실검증 |
| 새 키·FK·snapshot 버전 | 기존 Long recordId 유지, 신규 실행/item/attempt/event 타입 TBD. 템플릿 삭제와 실행 스냅샷/기록 보존·source 참조 방식 |
| unique·제약·collation | owner/candidate 대소문자 구분, user 활성 슬롯 하나, item/attempt/set 중복 방지, nullable 유일키와 사용자 이메일 기존 제약 |
| locking·격리·index | 사용자/루틴/실행 잠금 순서·deadlock rollback, 동시 시작/삭제/복구·세트 종결. owner/startedAt/id 날짜 index·실제 query plan |
| 시간 저장 | Instant precision·UTC round-trip·IANA zone 별도 보존·중단 interval. DB local date 함수 의존은 비교 후 결정 |
| migration·backfill·재시작 | 도구 TBD, 기존 데이터 baseline/upgrade·누락 세트 null·후보 종결 상태 보존 기간. update만으로 운영 보장 금지 |
| 무기한 중단과 conflict 보존 | R32 실행 TTL 임의 도입 금지. 로컬 conflict 삭제와 서버 감사/receipt 보관 기간은 별도 정책 |

구체 차이와 공식 DB 문서 출처는 [차이 분석 §6](backend-gap-analysis.md)에 기록했다. 조사만으로 최종 DDL·잠금 방식·migration 도구를 고정하지 않는다.

## 8. 검증 기준과 제품 제공 게이트

이번 실제 실행은 `env JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./gradlew test --rerun-tasks --console=plain`: **109 성공 / 실패 0 / 오류 0 / 건너뜀 0**, 14 suites, exit 0. H2/MockMvc 범위다. 잘못된 JAVA_HOME 및 캐시 권한 실패 2회는 테스트 사례 실패가 아닌 실행 환경 문제로 별도 기록했다. 상세 근거는 [차이 분석 §7](backend-gap-analysis.md).

후속 PR별 검증은 아래와 같이 나눈다.

| 계층 | 필수 사례 후보 |
|---|---|
| 기존 API 회귀 | Auth/User 변경 없음, owner·WITHDRAWN·잘못된 JWT, 필수/enum/null/0/ms, header 없는 구버전 body, 같은 candidate 같은/다른 payload, 페이지/Long ID/201 |
| 실행 상태 | 중복 종목 식별, 수동 다음 운동, skip/partial/완료, 중도 종료의 미시작 record 미생성, 진행률/달성률 분리, snapshot 불변·삭제 제한 |
| 저장 원자성 | 세트 중복·역순·누락·동시 요청, 최종 summary와 checkpoint 중복 합산 없음, record 생성 전후 실패 주입·rollback·receipt 복구 |
| 내구성 | 서버 재시작·앱 프로세스 kill·queue 재실행, 재로그인 같은 계정/다른 계정·토큰 rotation, pause 무기한·기간 제한 없음 |
| 권한 전환 | online 시작/offline 진행, 재시작 권한 확인, 정상 drain·수락 중 응답 유실, 강제 복구 대 이전 저장 경합·stale 종결·구버전 우회 경계 |
| 시간·집계 | DST/자정/월말·시계 변경, 루틴 중단 제외/단일 운동 pause 포함, 과거 미수집 null·0실적·부분 포함·루틴 이중 집계 없음 |
| 실DB/운영 | 선정 DB baseline/upgrade/constraint/lock/재시작 보존, HTTPS E2E·Secret·이메일/로그 검토. H2만으로 통과 처리 금지 |

미검증: 이번 Android 테스트/에뮬레이터/실기기/실서버 HTTPS, MySQL/PostgreSQL 연결·migration·보존·다중 서버, 신규 루틴 전 기능. test task에서 main/test 컴파일은 성공했으나 별도 build/bootJar는 실행하지 않았다.

## 9. 가장 먼저 진행할 범위와 남은 문제

다음 구현 요청을 받으면 **PR-0의 기존 API 회귀 유지·확인된 결함 검증**을 독립적으로 먼저 진행할 수 있다. 새 제품 기능의 첫 후보는 **PR-1A 합의 후 PR-5 기록 상세 및 PR-6 날짜 조회·달력·월간 집계**이며, 루틴 전체 완료까지 기다리지 않아도 된다. 동시에 루틴 계약(PR-1B)과 DB 비교(PR-2)를 검토할 수 있다.

루틴 구현 착수 전에는 부분 실적/Plank·attempt·권한 세대·revision·시간·단일 활성 슬롯·정상 전환 동기화 완료의 계약이 필요하다. DB 선정 전 공통 설계·JPA 개발이 가능한 범위와, 선정 DB에서만 주장할 수 있는 영속성·운영 지원을 구분한다. 세트 상세·계정별 내구 큐·기기 복구가 미완료인 상태에서는 R01~R35 전체 제공 완료로 보고하지 않는다.

이번 변경 파일은 `docs/backend-gap-analysis.md`, `docs/backend-api-proposal.md`, `docs/backend-implementation-plan.md`다. 공통 계약·앱·DB·의존성·Security 변경 없음. 다른 담당자에 즉시 필요한 코드 대응은 없으며 위 계약 리뷰가 후속 협업이다. 별도 commit/push/PR/배포를 수행하지 않으며 이 문서 작성 후 구현으로 자동 진행하지 않는다.
