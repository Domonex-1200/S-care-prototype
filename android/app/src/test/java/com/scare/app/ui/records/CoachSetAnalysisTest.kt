package com.scare.app.ui.records

import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.CameraView
import com.scare.app.data.remote.CoachEvidence
import com.scare.app.data.remote.CoachSetScore
import org.junit.Assert.*
import org.junit.Test

class CoachSetAnalysisTest {
    @Test fun `different camera views and identical rates do not produce trend feedback`() {
        val set = CoachSetScore(2, 4, 4, null, 80.0, (1..4).toSet(),
            (1..4).map { knee(it, "MET") }, cameraViews = (1..4).associateWith { CameraView.SIDE })
        val previous = set.copy(number = 1, score = 89.0, cameraViews = (1..4).associateWith { CameraView.FRONT })
        val notes = setObservations(ExerciseType.SQUAT, set, previous)
        assertTrue(notes.any { "확인한 항목" in it.text })
        assertFalse(notes.any { "초반" in it.text || "직전 세트" in it.text })
    }

    @Test fun `early and late comparisons use matching criteria from evaluated repetitions`() {
        val set = CoachSetScore(2, 6, 4, null, 80.0, setOf(1, 2, 4, 5), listOf(
            knee(1, "MET"), knee(2, "MET"), knee(4, "NOT_MET"), knee(5, "NOT_MET"),
            knee(6, "MET")
        ))
        val notes = setObservations(ExerciseType.SQUAT, set, set.copy(number = 1, score = 89.0))
        assertTrue(notes.any { "평가한 4회 중 2회" in it.text })
        assertTrue(notes.any { it.text == "측정 부족 · 2회" })
        assertTrue(notes.any { "초반 2/2회, 후반 0/2회" in it.text })
        assertTrue(notes.any { it.attention && "확인 4회 중 2회" in it.text })
        assertTrue(notes.any { "직전 세트 대비 · -9점" == it.text })
    }

    private fun knee(rep: Int, status: String) =
        CoachEvidence("s2-r$rep-lowest-KNEE", rep, "lowest", "KNEE", 90.0, null, null, status)
}
