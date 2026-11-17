package com.scare.app.session

import com.scare.app.analysis.common.ExercisePhase
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.FrameAnalysisResult
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.analysis.lunge.LungePhase
import com.scare.app.analysis.pushup.PushUpPhase
import com.scare.app.analysis.squat.SquatPhase
import java.time.Instant

internal class FakeSessionClock : SessionClock {
    var utc: Instant = Instant.parse("2026-10-21T00:00:00Z")
    var monotonicMs = 10_000L

    override fun utcNow(): Instant = utc

    override fun monotonicNowMs(): Long = monotonicMs

    fun advance(ms: Long) {
        monotonicMs += ms
        utc = utc.plusMillis(ms)
    }
}

internal class SessionTestFixture(
    repetitions: Int = 3,
    sets: Int = 2,
    val type: ExerciseType = ExerciseType.SQUAT
) {
    val clock = FakeSessionClock()
    private var id = 0
    private var sequence = 0L
    val controller = WorkoutSessionController(
        RepetitionWorkoutGoal(type, repetitions, sets), clock
    ) { "test-id-${++id}" }

    val state: WorkoutSessionState get() = controller.state

    fun start(baseline: Int = 0) {
        controller.start()
        emit(baseline)
    }

    fun emit(
        count: Int?,
        hasEvidence: Boolean = true,
        segment: Long = state.measurementSegmentId ?: -1L,
        seq: Long = sequence + 1,
        timestamp: Long = seq * 10,
        tracking: PoseTrackingStatus = PoseTrackingStatus.TRACKING,
        exerciseType: ExerciseType = type,
        phase: ExercisePhase? = topPhase(),
        evidence: WorkoutTopEvidence? = if (hasEvidence) {
            WorkoutTopEvidence(segment, seq, timestamp, exerciseType)
        } else null
    ): WorkoutTransition {
        sequence = maxOf(sequence, seq)
        return controller.onAnalysis(
            WorkoutAnalysisResult(
                measurementSegmentId = segment,
                sequenceNumber = seq,
                result = FrameAnalysisResult(
                    exerciseType = exerciseType,
                    timestampMs = timestamp,
                    trackingStatus = tracking,
                    phase = phase,
                    repetitionCount = count,
                    holdDurationMs = null,
                    feedback = emptyList()
                ),
                topEvidence = evidence
            )
        )
    }

    fun topPhase(): ExercisePhase = when (type) {
        ExerciseType.SQUAT -> SquatPhase.TOP
        ExerciseType.LUNGE -> LungePhase.TOP
        ExerciseType.PUSH_UP -> PushUpPhase.TOP
        ExerciseType.PLANK -> error("Not a repetition exercise")
    }

    fun save(): WorkoutSaveAttempt {
        controller.requestExit()
        controller.saveAndExit()
        return checkNotNull(state.saveAttempt)
    }

    fun resolve(
        status: WorkoutSaveStatus,
        attempt: WorkoutSaveAttempt = checkNotNull(state.saveAttempt)
    ): WorkoutTransition = controller.onSaveResult(attempt.candidateId, attempt.requestId, status)
}
