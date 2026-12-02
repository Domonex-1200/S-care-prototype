package com.scare.app.ui.records

import com.scare.app.analysis.common.CameraView
import com.scare.app.data.remote.AiFeedbackEvaluation
import com.scare.app.data.remote.CameraViewScore
import com.scare.app.data.remote.CoachSetScore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoachScoreExplanationTest {
    @Test fun `counted reps are still shown when too few can be evaluated for a set score`() {
        assertEquals("10회 중 6회의 자세를 평가했어요. 세트 점수에는 7회 이상이 필요해요.",
            setScoreUnavailableReason(set(10, 6)))
        assertNull(setScoreUnavailableReason(set(10, 7).copy(score = 83.0)))
    }

    @Test fun `the same workout reports different views independently`() {
        val set = set(3, 3).copy(cameraViews = mapOf(1 to CameraView.SIDE, 2 to CameraView.SIDE, 3 to CameraView.FRONT))
        val views = listOf(CameraViewScore(CameraView.SIDE, 2, 84.0), CameraViewScore(CameraView.FRONT, 1, 91.0))
        assertEquals("한 세트의 정면과 측면 동작은 촬영 방향별 점수에서 확인할 수 있어요.", setScoreUnavailableReason(set))
        assertEquals("정면과 측면에서 평가한 동작은 촬영 방향별 점수로 확인할 수 있어요.",
            workoutScoreUnavailableReason(evaluation(listOf(set)).copy(viewScores = views)))
    }

    @Test fun `a plank may have held time when turning prevented a posture score`() {
        val set = set(0, 0).copy(holdMs = 5_000, cameraView = CameraView.MIXED)
        assertEquals("유지 시간은 기록했어요. 촬영 방향이 달라졌거나 일부 구간에서 확인되지 않아 자세 점수는 미평가예요.",
            setScoreUnavailableReason(set))
    }

    @Test fun `an overall score requires enough evaluated sets`() {
        val first = set(3, 3).copy(score = 90.0)
        assertEquals("3세트 중 1세트를 평가했어요. 전체 점수에는 3세트 이상이 필요해요.",
            workoutScoreUnavailableReason(evaluation(listOf(first, set(3, 1).copy(number = 2),
                set(3, 0).copy(number = 3)))))
    }

    private fun set(accepted: Int, evaluated: Int) =
        CoachSetScore(1, accepted, evaluated, null, null, (1..evaluated).toSet(), emptyList())

    private fun evaluation(sets: List<CoachSetScore>) =
        AiFeedbackEvaluation(1, "READY", "READY", "", emptyList(), null, null, sets = sets)
}
