# 통합본 운동 상세 저장 계약

2026-11-16 통합본에 적용됩니다. 기존 필드를 유지하고 optional 필드를 추가했습니다.

| 필드 | 생성 요청 | 생성 응답 | 목록 응답 | 상세 응답 |
| --- | --- | --- | --- | --- |
| 기존 운동 요약 | 유지 | 유지 | 유지 | 유지 |
| `sessionDetails` | optional object | 저장된 값 | 저장된 값 | 저장된 값 |
| `poseMeasurements` | optional object | 저장된 값 | 생략 | 저장된 값 |

`poseMeasurements`는 JSON **객체**이며 JSON을 인코딩한 문자열이 아닙니다.
측정값이 있으면 유효한 `sessionDetails`와 `sets`가 필요합니다.
메인 Android의 `RecordSaveSnapshot`이 목표·세트·각도를 함께 고정하고 같은 `X-Candidate-Id`로 재시도합니다.
동일 ID로 다른 세트나 각도를 보내면 `409 EXERCISE_RECORD_IDEMPOTENCY_CONFLICT`입니다.

```json
{
  "sessionDetails": {
    "schemaVersion": 1,
    "goal": { "setCount": 1, "repetitionsPerSet": 1, "holdDurationMsPerSet": null },
    "sets": [{ "setNumber": 1, "status": "COMPLETED", "repetitionCount": 1, "holdDurationMs": null }],
    "endReason": "GOAL_COMPLETED"
  },
  "poseMeasurements": {
    "schemaVersion": 1,
    "exerciseType": "SQUAT",
    "measurementType": "REPETITIONS",
    "sets": [{
      "setNumber": 1,
      "repetitions": [{
        "repetitionNumber": 1, "side": "LEFT", "incomplete": false,
        "start": { "KNEE": 170 }, "lowest": { "KNEE": 90 }, "end": { "KNEE": 170 }
      }]
    }]
  }
}
```

위 예시는 기존 최상위 요약에 추가되는 필드만 보여 줍니다. 전체 요청은
`backend/src/test/resources/posefeedback/squat-2x12-request.json`에 있습니다.

- 세트 번호와 반복 번호는 1부터 시작하며 측정값은 실제 세트·반복 범위를 넘을 수 없습니다.
- 각도는 유한한 0~180도입니다. 수집하지 못한 시작·최저점·종료 샘플은 `null`로 남깁니다.
- 플랭크는 `measurementType=HOLD`, 세트별 `acceptedHoldMs`, `measuredFrames`,
  `angleRangesDeg: { "BODY_ALIGNMENT": { "min": 168, "max": 179 } }`를 사용합니다.
- 측정 JSON은 최대 256 KiB, 측정 세트 최대 100개, 반복 측정 최대 2,000개입니다.
- 완료·부분 저장 상태와 세트별 실제 수행 합계는 기존 `SessionDetailsValidator`를 따릅니다.
- 이전 클라이언트와 과거 데이터는 추가 필드 없이도 동작합니다. 없는 각도·점수는 임의로 채우지 않습니다.
- 자세 평가 엔드포인트는 PostgreSQL 브랜치 구현을 유지합니다. 시험용 채점은 기본 비활성이며
  기록 상세의 관절 각도 복원은 채점·AI 공급자 없이 동작합니다.
