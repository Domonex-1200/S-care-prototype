package com.scare.backend.domain.posefeedback;

import java.util.List;

/** Short practice cues. Measurement thresholds remain owned by the scoring rubric. */
final class CoachCues {
    private CoachCues() {}

    static String label(String exercise, String metric, String sample) {
        if (metric.equals("FRONT_KNEE_INWARD")) return "정면에서 본 무릎의 안쪽 움직임";
        if (metric.equals("FRONT_KNEE_DIFFERENCE")) return "정면에서 본 양쪽 무릎 움직임의 차이";
        if (exercise.equals("LUNGE") && metric.equals("LEFT_KNEE")) return "왼발을 앞에 뒀을 때의 깊이";
        if (exercise.equals("LUNGE") && metric.equals("RIGHT_KNEE")) return "오른발을 앞에 뒀을 때의 깊이";
        if (metric.endsWith("KNEE")) return exercise.equals("PLANK") ? "무릎 펴짐" : "내려간 깊이";
        return switch (metric) {
            case "HIP" -> "엉덩이 굽힘";
            case "BODY_ALIGNMENT" -> "몸통 정렬";
            case "ELBOW" -> exercise.equals("PLANK") ? "팔꿈치 받침 자세"
                    : sample.equals("end") ? "올라온 뒤 팔 펴짐" : "내려갈 때 팔 굽힘";
            default -> "내려갈 때 상체 자세";
        };
    }

    static List<String> forMeasurement(String exercise, String metric, String sample, Double observed) {
        String focus = metric.endsWith("KNEE") ? "KNEE" : metric;
        return switch (exercise + "/" + focus) {
            case "SQUAT/FRONT_KNEE_INWARD" -> List.of("앉을 때 무릎을 발끝이 향하는 쪽으로 움직여 보세요.");
            case "SQUAT/FRONT_KNEE_DIFFERENCE" -> List.of("양쪽 무릎이 비슷한 방향으로 움직이는지 정면에서 확인하면서 천천히 앉아 보세요.");
            case "SQUAT/KNEE" -> observed != null && observed < 65
                    ? List.of("지금보다 조금 얕게 앉고, 발바닥으로 바닥을 밀어서 올라와 보세요.")
                    : observed != null && observed > 100
                    ? List.of("발바닥을 바닥에 붙인 채, 편한 만큼만 조금 더 앉아 보세요.",
                        "의자에 살짝 앉는 느낌으로 내려갔다가 천천히 일어나 보세요.")
                    : List.of("발바닥 전체로 바닥을 누른 채 천천히 일어나 보세요.",
                        "다음 세트도 같은 깊이로 내려가는 데 집중해 보세요.");
            case "SQUAT/HIP" -> List.of("뒤에 의자가 있다고 생각하고 엉덩이를 살짝 뒤로 보내 보세요.",
                    "엉덩이와 무릎을 함께 굽힌다는 느낌으로 천천히 내려가 보세요.");
            case "SQUAT/TRUNK_INCLINATION", "SQUAT/TRUNK_MINUS_SHANK" ->
                    List.of("내려갈 때 시선을 앞쪽에 두고 가슴을 살짝 들어 보세요.",
                            "가슴이 먼저 떨어지지 않게 끝까지 천천히 앉아 보세요.");
            case "LUNGE/KNEE" -> observed != null && observed < 65
                    ? List.of("내려가는 깊이를 조금 줄이고, 앞발 전체로 바닥을 받쳐 보세요.")
                    : List.of("앞발 전체를 누른 채 뒷무릎을 바닥 쪽으로 천천히 내려 보세요.",
                    "한 발씩 내려갈 때 앞발로 바닥을 가볍게 밀며 일어나 보세요.");
            case "LUNGE/HIP", "LUNGE/TRUNK_INCLINATION" ->
                    List.of("시선을 앞에 두고, 몸을 앞으로 보내기보다 아래로 내려 보세요.",
                            "몸통을 편하게 세운 채 같은 속도로 내려갔다 올라와 보세요.");
            case "PUSH_UP/ELBOW" -> sample.equals("end")
                    ? List.of("바닥을 밀어 팔이 편하게 펴진 뒤 다음 동작을 시작해 보세요.")
                    : observed != null && observed > 100
                    ? List.of("몸통을 길게 유지하고, 편한 범위에서 팔꿈치를 조금 더 굽혔다 펴 보세요.")
                    : List.of("내려가는 속도를 늦추고 팔꿈치를 편한 범위에서 굽혔다 펴 보세요.",
                            "내려가는 깊이를 일정하게 맞춰 보세요.");
            case "PUSH_UP/BODY_ALIGNMENT" -> List.of("배에 가볍게 힘을 주고 가슴과 엉덩이가 함께 움직이게 해 보세요.",
                    "올라올 때 허리만 먼저 들리지 않게 몸을 한 덩어리처럼 움직여 보세요.");
            case "PLANK/BODY_ALIGNMENT", "PLANK/HIP" ->
                    List.of("배에 살짝 힘을 주고 어깨부터 발목까지 길게 뻗어 보세요.",
                            "엉덩이가 위나 아래로 움직이면 어깨와 엉덩이 높이를 천천히 맞춰 보세요.");
            case "PLANK/ELBOW" -> List.of("팔꿈치를 어깨 아래에 두고 팔뚝으로 바닥을 눌러 보세요.",
                    "팔꿈치에만 기대지 말고 양쪽 팔뚝으로 힘을 나눠 보세요.");
            case "PLANK/KNEE" -> List.of("발끝으로 바닥을 받치고 무릎을 편하게 유지해 보세요.",
                    "다리가 흔들리면 잠깐 쉬었다가 발끝부터 자세를 다시 잡아 보세요.");
            default -> List.of();
        };
    }
}
