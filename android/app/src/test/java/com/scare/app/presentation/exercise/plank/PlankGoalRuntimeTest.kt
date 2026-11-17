package com.scare.app.presentation.exercise.plank

import com.google.gson.JsonParser
import com.scare.app.analysis.common.ExerciseSessionStatus
import com.scare.app.data.mapper.RecordSaveSnapshot
import com.scare.app.analysis.plank.PlankAnalyzer
import com.scare.app.analysis.plank.PlankThresholds
import com.scare.app.presentation.exercise.session.WorkoutUserEvent.*
import com.scare.app.session.PlankWorkoutGoal
import com.scare.app.session.WorkoutEventDisposition
import com.scare.app.session.WorkoutSessionProgress
import org.junit.Assert.*
import org.junit.Test

class PlankGoalRuntimeTest {
    private val clock = PlankTestClock()
    private val config = PlankSessionConfig(PlankWorkoutGoal(2000, 2))
    private val runtime = PlankHoldRuntime(clock, PlankAnalyzer(plankQuality, config.thresholds), config)
    private fun feed(time: Long, error: Boolean = false, confidence: Float = 0.9f) =
        plankFrame(time, error = error, confidence = confidence).let { runtime.onFrame(it, runtime.captureInput(time)) }
    private fun start() { runtime.onUserEvent(START) }
    @Test fun `baseline target cap immutable completed set and no automatic next set`() {
        start(); feed(1000)
        assertEquals(0L, runtime.snapshot().acceptedHoldDurationMs)
        feed(2000); assertEquals(1000L, runtime.snapshot().currentSetHoldDurationMs)
        val pending = runtime.captureInput(3500)
        feed(3000) // Input timestamp is earlier than pending and is rejected: no accidental progress.
        assertEquals(1000L, runtime.snapshot().acceptedHoldDurationMs)
        runtime.onFrame(plankFrame(3500), pending)
        val resting = runtime.snapshot()
        assertEquals(WorkoutSessionProgress.RESTING, resting.progress)
        assertEquals(listOf(2000L), resting.completedSetHoldDurations)
        assertEquals(2000L, resting.acceptedHoldDurationMs)
        assertEquals(0L, resting.currentSetHoldDurationMs)
        assertNull(runtime.captureInput(10000))
        clock.now = 100000
        assertEquals(WorkoutSessionProgress.RESTING, runtime.snapshot().progress)
        assertThrows(UnsupportedOperationException::class.java) { (resting.completedSetHoldDurations as MutableList<Long>).clear() }
        runtime.onUserEvent(START_NEXT_SET)
        assertEquals(WorkoutEventDisposition.REJECTED, runtime.onUserEvent(START_NEXT_SET))
        assertEquals(WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
        assertEquals(2, runtime.snapshot().currentSetNumber)
        feed(20000) // Overshoot from set 1 never becomes set 2 time.
        assertEquals(0L, runtime.snapshot().currentSetHoldDurationMs)
        assertEquals(listOf(2000L), resting.completedSetHoldDurations)
    }
    @Test fun `next set rejects old pending input requires baseline and completes exactly once`() {
        start(); feed(1000)
        val completing = runtime.captureInput(3000)
        val old = runtime.captureInput(4000)
        runtime.onFrame(plankFrame(3000), completing)
        runtime.onUserEvent(START_NEXT_SET)
        val segment = runtime.snapshot().measurementSegmentId
        assertNull(runtime.onFrame(plankFrame(4000), old))
        assertEquals(segment, runtime.snapshot().measurementSegmentId)
        feed(5000); assertEquals(2000L, runtime.snapshot().acceptedHoldDurationMs)
        clock.now = 15000; clock.utc = clock.utc.plusSeconds(15)
        feed(7000)
        val final = runtime.snapshot()
        assertEquals(ExerciseSessionStatus.COMPLETED, final.sessionStatus)
        assertEquals(WorkoutSessionProgress.FINISHED, final.progress)
        assertEquals(listOf(2000L, 2000L), final.completedSetHoldDurations)
        assertEquals(4000L, final.outcome?.acceptedHoldDurationMs)
        val measurements = checkNotNull(final.outcome).poseMeasurements
        assertEquals(listOf(1, 2), measurements.map { it.setNumber })
        assertEquals(listOf(2000L, 2000L), measurements.map { it.acceptedHoldMs })
        assertEquals(listOf(2L, 2L), measurements.map { it.measuredFrames })
        assertTrue(measurements.all { it.ranges.size == 3 })
        val json = JsonParser.parseString(checkNotNull(
            RecordSaveSnapshot.from(checkNotNull(final.outcome)).poseMeasurementsJson
        )).asJsonObject
        assertEquals("PLANK", json.get("exerciseType").asString)
        assertEquals("HOLD", json.get("measurementType").asString)
        val exported = json.getAsJsonArray("sets").map { it.asJsonObject }
        assertEquals(listOf(1, 2), exported.map { it.get("setNumber").asInt })
        assertEquals(listOf(2000L, 2000L), exported.map { it.get("acceptedHoldMs").asLong })
        assertTrue(exported.all { it.getAsJsonObject("angleRangesDeg").has("BODY_ALIGNMENT") })
        assertEquals(15000L, final.durationMs)
        clock.now = 99999
        assertNull(runtime.captureInput(10000))
        assertEquals(WorkoutEventDisposition.IGNORED, runtime.onUserEvent(START_NEXT_SET))
        assertEquals(final, runtime.snapshot())
        assertThrows(UnsupportedOperationException::class.java) { (final.outcome!!.completedSetHoldDurations as MutableList<Long>).clear() }
    }
    @Test fun `pause error and confidence gaps never advance the target and each recovery rebaselines`() {
        start(); feed(1000); feed(2000)
        runtime.onUserEvent(PAUSE); clock.now = 30000
        assertEquals(1000L, runtime.snapshot().acceptedHoldDurationMs)
        assertEquals(30000L, runtime.snapshot().durationMs)
        runtime.onUserEvent(RESUME); feed(40000)
        assertEquals(1000L, runtime.snapshot().currentSetHoldDurationMs)
        feed(41000, error = true); feed(50000)
        assertEquals(1000L, runtime.snapshot().currentSetHoldDurationMs)
        feed(51000, confidence = 0.1f); feed(60000)
        assertEquals(1000L, runtime.snapshot().currentSetHoldDurationMs)
        feed(61000)
        assertEquals(WorkoutSessionProgress.RESTING, runtime.snapshot().progress)
        assertEquals(2000L, runtime.snapshot().acceptedHoldDurationMs)
    }
    @Test fun `rest exit cancel and discard preserve completed values`() {
        start(); feed(1000); feed(3000)
        runtime.onUserEvent(REQUEST_EXIT)
        assertEquals(WorkoutSessionProgress.EXIT_CONFIRMING, runtime.snapshot().progress)
        runtime.onUserEvent(CONTINUE_WORKOUT)
        assertEquals(WorkoutSessionProgress.RESTING, runtime.snapshot().progress)
        runtime.onUserEvent(REQUEST_EXIT); runtime.onUserEvent(REQUEST_DISCARD)
        runtime.onUserEvent(CANCEL_DISCARD); runtime.onUserEvent(CONTINUE_WORKOUT)
        assertEquals(WorkoutSessionProgress.RESTING, runtime.snapshot().progress)
        runtime.onUserEvent(REQUEST_EXIT); runtime.onUserEvent(REQUEST_DISCARD); runtime.onUserEvent(CONFIRM_DISCARD)
        assertEquals(ExerciseSessionStatus.CANCELLED, runtime.snapshot().sessionStatus)
        assertEquals(listOf(2000L), runtime.snapshot().completedSetHoldDurations)
        assertNull(runtime.snapshot().outcome)
    }
    @Test fun `warning frames count toward exact target`() {
        start()
        for (time in listOf(1000L, 2000L, 3000L)) {
            val frame = plankFrame(time, warning = true)
            runtime.onFrame(frame, runtime.captureInput(time))
        }
        assertEquals(WorkoutSessionProgress.RESTING, runtime.snapshot().progress)
        assertEquals(listOf(2000L), runtime.snapshot().completedSetHoldDurations)
    }
    @Test fun `no pose gap does not finish target and recovery starts with baseline`() {
        start(); feed(1000); feed(2000)
        runtime.onFrame(plankFrame(10000).copy(points = emptyMap()), runtime.captureInput(10000))
        feed(20000)
        assertEquals(1000L, runtime.snapshot().currentSetHoldDurationMs)
        feed(21000)
        assertEquals(WorkoutSessionProgress.RESTING, runtime.snapshot().progress)
    }    @Test fun `configured thresholds reach analyzer without changing INITIAL`() {
        val frozen = config.copy(thresholds = PlankThresholds.INITIAL.copy(elbowMinDeg = 95.0))
        val vm = PlankExerciseViewModel { it() }
        vm.configureSession(clock, plankQuality, config = frozen); vm.onUserEvent(START)
        val frame = plankFrame(1000)
        vm.onSourcedPoseFrame(frame, vm.capturePoseInput(1000))
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        assertTrue(vm.uiState.feedback.any { it.code.value == "PLANK_ELBOW_ANGLE" })
        assertEquals(80.0, PlankThresholds.INITIAL.elbowMinDeg, 0.0)
    }
    @Test fun `default config matches INITIAL and validates threshold ordering finite angles and offsets`() {
        assertEquals(PlankThresholds.INITIAL, config.thresholds)
        listOf(PlankThresholds.INITIAL.copy(elbowMinDeg = 110.0),
            PlankThresholds.INITIAL.copy(bodyWarningMinDeg = 175.0),
            PlankThresholds.INITIAL.copy(kneeWarningMinDeg = 175.0),
            PlankThresholds.INITIAL.copy(shoulderElbowGoodMaxOffset = 0.2),
            PlankThresholds.INITIAL.copy(bodyGoodMinDeg = Double.NaN),
            PlankThresholds.INITIAL.copy(elbowMaxDeg = Double.POSITIVE_INFINITY),
            PlankThresholds.INITIAL.copy(elbowMinDeg = -1.0),
            PlankThresholds.INITIAL.copy(kneeGoodMinDeg = 181.0)).forEach {
            assertThrows(IllegalArgumentException::class.java) { config.copy(thresholds = it) }
        }
    }
}