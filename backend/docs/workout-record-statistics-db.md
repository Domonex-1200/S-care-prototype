# 운동 기록 날짜·통계 DB 검토 사항

상태: 공통 JPA 구현 및 **DB 검토 요구사항**. DBMS·Migration 도구는 TBD다. MySQL/PostgreSQL에서 인덱스·실행계획·성능·재시작 보존을 검증한 문서가 아니다.

## 이번 실제 쿼리 구조

`ExerciseRecordRepository`는 다음 사용자·UTC 범위 조건을 사용한다. 시간대 변환은 Java에서 하며 DB별 DATE/CONVERT_TZ/AT TIME ZONE 함수에 의존하지 않는다.

```sql
WHERE owner_id = :ownerId
  AND started_at >= :startInclusive
  AND started_at < :endExclusive
```

- 필터 목록: 기존 Entity 페이지와 count, `started_at DESC, id DESC` 정렬. 파라미터 없는 목록은 기존 owner 조건만 사용한다.
- 달력: started_at만 scalar projection으로 조회하고 Java에서 지역 날짜별 count를 만든다. JSON payload/owner Entity를 읽는 N+1이 필요 없다.
- 월 요약: started_at + payload projection만 조회하고 JSON의 실제 수신 수치를 Java에서 합산한다. 개별 기록/전체 실행의 join을 사용하지 않는다.
- 두 projection은 서비스 readOnly 트랜잭션 안에서 Stream을 소비하고 try-with-resources로 닫는다. Hibernate 1차 캐시에 모든 Entity를 적재하지 않는 구조다. JDBC 드라이버의 실제 buffering/서버 cursor/fetch-size 효과는 DB별로 검증해야 하며 메모리 상한 보장을 주장하지 않는다.

월별 API는 월의 UTC 범위에 한정되며 전체 사용자 이력을 애플리케이션으로 가져와서 필터하지 않는다. 단, 해당 월의 JSON payload를 모두 읽으므로 대량 기록에서는 LOB 비용이 남는다. 여러 endpoint 요청 사이 동일 snapshot이나 DB별 격리 수준을 새로 강제하지 않는다.

## 인덱스 요구사항 — 아직 적용하지 않음

기존 owner/candidate unique는 유지한다. 날짜 필터·정렬을 위해 다음 복합 인덱스를 DB 담당자가 검토해야 한다.

```sql
-- 이름·문법·정렬 방향·배포 절차는 선정 DB와 migration 리뷰 후 확정한다.
CREATE INDEX idx_record_owner_started_id
    ON exercise_records (owner_id, started_at, id);
```

예시는 제안이며 이번 작업에서 실행하거나 Entity @Index를 추가하지 않았다. 외부 DB의 validate 프로필은 이 인덱스를 자동 생성하거나 존재를 보장하지 않는다. 다음을 선정 DB에서 확인한다.

1. 소유자·날짜 범위 scan 및 역방향 정렬, 페이지/count의 EXPLAIN/ANALYZE. owner별 데이터 분포와 월/장기 범위 차이.
2. 기존 unique 인덱스와 중복 여부, 추가 인덱스의 쓰기 비용, 실제 collation/Instant 정밀도, 적용 중 잠금 및 rollback/백업 절차.
3. payload의 실제 MySQL LOB / PostgreSQL OID 매핑과 읽기 트랜잭션, 문자셋·네트워크 비용. LOB를 포함한 covering index는 제안하지 않는다.
4. 오래된 계정의 페이지 offset 비용, 한 달에 기록이 매우 많은 경우의 LOB 메모리/지연. 운영 임계치·기간 제한·캐싱은 실측 후 결정한다.
5. 통계용 수치/세트 정규화 또는 검토된 집계 테이블의 필요성. JSON field의 DB별 native 쿼리를 공통 JPA 경로에 임의 추가하지 않는다. 미수집 여부와 0을 migration 시에도 보존한다.

H2 성공은 실제 영속 DB 실행계획·잠금·마이그레이션·데이터 보존의 증거가 아니다. 이번 작업은 Entity/컬럼/DDL·영속 식별자 변경이 없다.

## 루틴 연결 후 중복 집계 방지 게이트

현재 루틴 실행 테이블/기록 연결은 미구현이다. 이번 집계 입력은 exercise_records뿐이며 전체 루틴 실행 헤더를 더하지 않는다. 같은 owner/candidate 재시도는 1행이므로 1회만 반영하는 동시 요청 검증을 추가했다. 이를 루틴 통합 검증 완료로 표현하지 않는다.

향후 루틴 연결 PR에서 다음 테스트를 필수로 실행한다.

- 루틴 1회 + 실제 시작한 운동 N개 기록을 저장했을 때 workoutCount=N. 루틴 헤더 때문에 N+1이 되지 않아야 한다.
- 같은 종목을 두 항목에 배치해 수행하면 2개 운동 기록으로 각각 집계. 종목명으로 병합하지 않는다.
- 미시작/skip 항목은 개별 record와 집계 기여 없음. 시작한 부분/0실적 record는 이번 포함 정책에 따라 한 번 반영한다.
- 항목·시도·candidate의 영속 유일 관계를 검토하고, 체크포인트와 최종 record의 이중 생성/재전송을 막는다. 다른 candidate를 임의 발급한 중복 행은 통계 계층이 추측해서 제거하지 않는다.
- 한 record를 여러 세트/checkpoint에 join하더라도 count·duration·실적을 행 수만큼 증폭하지 않아야 한다. 이번 단일 테이블 입력 경계를 유지하거나 검토된 중복 제거 설계를 적용한다.
- 같은 실행 시작·항목 종료·rollback·원본 루틴 삭제·중단 재개·재시작 후 조회에서 count가 유지되는지 실제 DB와 Android로 확인한다.

이 게이트는 원본 정책 R04/R05/R06/R10/R17/R19/R34/R35의 후속 연결 검증을 추적하며, 루틴 기능을 이번 통계 PR에 구현한 것으로 간주하지 않는다.
