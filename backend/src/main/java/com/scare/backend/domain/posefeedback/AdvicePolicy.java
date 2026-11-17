package com.scare.backend.domain.posefeedback;

import java.util.*;
import java.util.regex.Pattern;
import static com.scare.backend.domain.posefeedback.PilotPoseScorer.Status.*;

/** Conservative action-only language. No observation claims, numbers or free text are accepted.
 * The model composes a sentence within this grammar; the accepted original sentence is retained. */
final class AdvicePolicy {
    private static final String PREFIX = "(?:다음 반복에서는 |다음에는 )?(?:무리하지 않는 범위에서 |편안한 범위에서 )?";
    static String action(PilotPoseScorer.Evidence e) {
        if (e.status() == NOT_EVALUABLE) return null;
        if (e.status() == MET) return switch (e.metric()) {
            case "KNEE", "LEFT_KNEE", "RIGHT_KNEE" -> "현재의 무릎 자세를 유지해";
            case "ELBOW" -> "현재의 팔꿈치 자세를 유지해";
            case "BODY_ALIGNMENT" -> "몸통 정렬을 유지해";
            case "HIP" -> "현재의 고관절 자세를 유지해";
            case "TRUNK_INCLINATION", "TRUNK_MINUS_SHANK" -> "현재의 상체 자세를 유지해";
            default -> null;
        };
        return switch (e.metric()) {
            case "KNEE", "LEFT_KNEE", "RIGHT_KNEE" -> e.observedRangeDeg() != null ? "무릎을 편안하게 펴"
                    : e.observedDeg() > 100 ? "무릎을 조금 더 굽혀" : "무릎 굽힘을 조금 줄여";
            case "ELBOW" -> e.sample().equals("end") ? "팔꿈치를 편안하게 펴"
                    : e.observedRangeDeg() != null ? "팔꿈치 굽힘을 편안하게 조절해"
                    : e.observedDeg() > 100 ? "팔꿈치를 조금 더 굽혀" : "팔꿈치 굽힘을 조금 줄여";
            case "BODY_ALIGNMENT" -> "어깨부터 발목까지 몸을 일직선에 가깝게 유지해";
            case "HIP" -> e.observedDeg() > 110 ? "고관절을 조금 더 굽혀" : "고관절 굽힘을 조금 줄여";
            case "TRUNK_INCLINATION" -> "상체를 조금 더 세워";
            case "TRUNK_MINUS_SHANK" -> "상체와 정강이의 기울기 차이를 줄여";
            default -> null;
        };
    }
    static String constraint(PilotPoseScorer.Evidence e) {
        String action = action(e);
        return action == null ? "출력하지 마세요" : "행동 문장만: [다음 반복에서는 |다음에는 ] [무리하지 않는 범위에서 |편안한 범위에서 ] "
                + action + " [보세요.|주세요.]. 대괄호 앞부분은 선택. 관측·숫자·추가 문장 금지.";
    }
    static boolean accepts(String message, PilotPoseScorer.Evidence e) {
        String action = action(e);
        return action != null && message != null && message.length() <= 200
                && Pattern.matches(PREFIX + Pattern.quote(action) + " (?:보세요|주세요)\\.", message);
    }
}
