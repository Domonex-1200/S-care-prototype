package com.scare.app.analysis.common

import com.scare.app.analysis.pushup.PushUpFeedbackCode
import org.junit.Assert.*
import org.junit.Test

class RepetitionPhaseComparisonTest {
    private val correction = PostureFeedback(PushUpFeedbackCode.BODY_MISALIGNMENT, FeedbackSeverity.WARNING, BodyPart.HIP)

    @Test fun `same bend on descent and return is evaluated independently`() {
        val visited = mutableListOf<Int>()
        val comparison = RepetitionPhaseComparison(160.0, 100.0, correction) { sample, slot ->
            visited += slot
            sample.angles.getValue(PoseAngle.BODY_ALIGNMENT) >= 170
        }
        val angles = listOf(160.0, 140.0, 120.0, 98.0, 120.0, 140.0, 160.0)
        val result = angles.mapIndexed { index, elbow ->
            comparison.observe(PoseAngleSample(index * 30L, mapOf(PoseAngle.ELBOW to elbow,
                PoseAngle.BODY_ALIGNMENT to if (index == 2 || index == 4) 167.0 else 175.0),
                MeasuredSide.LEFT, PoseAngle.ELBOW), index in setOf(0, 6), index == 3)
        }
        assertEquals((0..6).toList(), visited)
        assertNull(result[3])
        assertEquals(correction, result.last())
    }
}
