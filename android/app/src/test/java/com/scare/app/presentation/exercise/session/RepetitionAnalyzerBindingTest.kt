package com.scare.app.presentation.exercise.session

import com.scare.app.analysis.lunge.LungePhase
import com.scare.app.analysis.lunge.LungeThresholds
import com.scare.app.analysis.pushup.PushUpThresholds
import com.scare.app.analysis.squat.SquatThresholds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RepetitionAnalyzerBindingTest {
    @Test
    fun `lunge TOP phase with ankle tie does not certify bent knees`() {
        val binding = RepetitionAnalyzerBinding.lunge(testQuality)
        binding.analyzer.analyze(RepetitionPoseFixture.knees(10))
        val bent = RepetitionPoseFixture.knees(20, 120.0, 120.0)
        val result = binding.analyzer.analyze(bent)
        assertEquals(LungePhase.TOP, result.phase)
        assertFalse(binding.confirmsTop(bent, result))
        val top = RepetitionPoseFixture.knees(30)
        assertTrue(binding.confirmsTop(top, binding.analyzer.analyze(top)))
    }

    @Test
    fun `squat shares custom TOP threshold with its analyzer`() {
        val binding = RepetitionAnalyzerBinding.squat(testQuality,
            SquatThresholds.INITIAL.copy(kneeTopMinDeg = 175.0))
        val notReady = RepetitionPoseFixture.knees(10, 170.0)
        assertFalse(binding.confirmsTop(notReady, binding.analyzer.analyze(notReady)))
        val ready = RepetitionPoseFixture.knees(20, 179.0)
        assertTrue(binding.confirmsTop(ready, binding.analyzer.analyze(ready)))
    }

    @Test
    fun `lunge requires both knees and shares configured TOP threshold`() {
        val binding = RepetitionAnalyzerBinding.lunge(testQuality,
            LungeThresholds.INITIAL.copy(kneeTopMinDeg = 175.0))
        val oneBent = RepetitionPoseFixture.knees(10, 179.0, 170.0)
        assertFalse(binding.confirmsTop(oneBent, binding.analyzer.analyze(oneBent)))
        val both = RepetitionPoseFixture.knees(20, 179.0)
        assertTrue(binding.confirmsTop(both, binding.analyzer.analyze(both)))
    }

    @Test
    fun `pushup shares configured TOP threshold`() {
        val binding = RepetitionAnalyzerBinding.pushUp(testQuality,
            PushUpThresholds.INITIAL.copy(elbowTopMinDeg = 175.0))
        val bent = RepetitionPoseFixture.pushUp(10, 170.0)
        assertFalse(binding.confirmsTop(bent, binding.analyzer.analyze(bent)))
        val top = RepetitionPoseFixture.pushUp(20, 179.0)
        assertTrue(binding.confirmsTop(top, binding.analyzer.analyze(top)))
    }

    @Test
    fun `lunge and pushup numerical TOP boundary matches existing tolerance`() {
        val lunge = RepetitionAnalyzerBinding.lunge(testQuality)
        val pushup = RepetitionAnalyzerBinding.pushUp(testQuality)
        val lungeFrame = RepetitionPoseFixture.knees(10, 160.0)
        val pushupFrame = RepetitionPoseFixture.pushUp(10, 160.0)
        assertTrue(lunge.confirmsTop(lungeFrame, lunge.analyzer.analyze(lungeFrame)))
        assertTrue(pushup.confirmsTop(pushupFrame, pushup.analyzer.analyze(pushupFrame)))
    }

    @Test
    fun `evidence requires tracking geometry and exactly the same frame timestamp`() {
        val binding = RepetitionAnalyzerBinding.squat(testQuality)
        val frame = RepetitionPoseFixture.knees(10)
        val result = binding.analyzer.analyze(frame)
        assertTrue(binding.confirmsTop(frame, result))
        assertFalse(binding.confirmsTop(frame.copy(timestampMs = 20), result))
        val low = frame.copy(timestampMs = 30, points = frame.points.mapValues {
            it.value.copy(visibility = 0.1f, presence = 0.1f)
        })
        assertFalse(binding.confirmsTop(low, binding.analyzer.analyze(low)))
        assertFalse(binding.confirmsTop(frame.copy(sourceWidth = 0), result))
    }
}
