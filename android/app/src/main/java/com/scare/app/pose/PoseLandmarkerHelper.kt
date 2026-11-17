package com.scare.app.pose

import android.content.Context
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker

class PoseLandmarkerHelper(
    context: Context,
    private val listener: Listener,
    private val workoutInputProvider: (Long) -> PoseInputToken? = { null },
    private val onSourcedResult: (PoseFrame, PoseInputToken?) -> Unit = { _, _ -> }
) {

    private val poseLandmarker: PoseLandmarker
    private val inputTracker = PoseInputTracker()
    @Volatile private var isClosed = false

    init {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath(MODEL_NAME)
            .build()

        val options = PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumPoses(1)
            .setMinPoseDetectionConfidence(0.5f)
            .setMinPosePresenceConfidence(0.5f)
            .setMinTrackingConfidence(0.5f)
            .setResultListener { result, input ->
                val metadata = inputTracker.take(result.timestampMs())
                if (isClosed) return@setResultListener
                val frame = PoseFrameMapper.map(
                    result = result,
                    sourceWidth = input.width,
                    sourceHeight = input.height
                )

                listener.onResults(frame)
                onSourcedResult(frame, metadata?.workoutToken)
            }
            .setErrorListener { error ->
                listener.onError(
                    error.message ?: "Unknown MediaPipe error"
                )
            }
            .build()

        poseLandmarker =
            PoseLandmarker.createFromOptions(context, options)
    }

    fun detectAsync(
        mpImage: MPImage,
        timestampMs: Long,
        input: PoseInputMetadata = captureInput(timestampMs)
    ) {
        require(input.timestampMs == timestampMs)
        if (isClosed || !inputTracker.register(input)) return
        try {
            poseLandmarker.detectAsync(mpImage, timestampMs)
        } catch (error: Exception) {
            inputTracker.forget(timestampMs)
            throw error
        }
    }

    fun captureInput(timestampMs: Long): PoseInputMetadata =
        PoseInputMetadata(timestampMs, workoutInputProvider(timestampMs))

    fun close() {
        isClosed = true
        inputTracker.close()
        poseLandmarker.close()
    }

    interface Listener {

        fun onResults(
            frame: PoseFrame
        )

        fun onError(message: String)
    }

    companion object {
        private const val MODEL_NAME =
            "pose_landmarker_lite.task"
    }
}
