---
name: scare-coaching-review
description: Review or update S-care workout posture scores, repetition evidence, and reusable AI exercise feedback prompts.
---

# S-care 코칭 검토

- 서버의 `PilotPoseScorer`에서 참고 점수와 평가 자격을 확인한다. 운동 완료 횟수와 자세 평가 횟수를 따로 집계한다. 데이터가 부족하면 해당 자세는 미평가로 표시한다.
- 정상 동작, 한 항목만 기준을 벗어난 동작, 관측이 유실된 동작을 같은 운동으로 비교한다. 세트·회차의 점수와 측정 항목이 일치하는지 확인한다.
- `MemberGptFeedback`과 `backend/src/main/resources/posefeedback/`의 현재 프롬프트를 함께 읽는다. 점수는 서버에서 계산한다. 모델은 확인된 근거와 허용 문구로 잘한 점과 다음 운동에서 해볼 동작을 골라야 한다.
- 개선 항목의 빈도와 점수 영향을 확인한다. 한 번의 관측은 해당 회차의 근거로만 쓴다. 영상에 없는 통증·부상·피로·원인은 설명하지 않는다.
- 완료 화면의 기록 저장, 참고 점수, AI 동의, 피드백 대기와 실패 화면을 검증한다. 실제 카메라로 확인한 범위는 테스트 결과에서 명시한다.
