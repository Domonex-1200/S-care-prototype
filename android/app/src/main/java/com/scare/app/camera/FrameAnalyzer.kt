package com.scare.app.camera

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.scare.app.pose.PoseLandmarkerHelper

class FrameAnalyzer(
    private val poseLandmarkerHelper: PoseLandmarkerHelper
) : ImageAnalysis.Analyzer {

    override fun analyze(image: ImageProxy) {

        val frameTime = SystemClock.uptimeMillis()
        val rotationDegrees = image.imageInfo.rotationDegrees

        try {
            val input = poseLandmarkerHelper.captureInput(frameTime)
            val bitmapBuffer = Bitmap.createBitmap(
                image.width,
                image.height,
                Bitmap.Config.ARGB_8888
            )

            image.planes[0].buffer.rewind()

            bitmapBuffer.copyPixelsFromBuffer(
                image.planes[0].buffer
            )

            val matrix = Matrix().apply {
                postRotate(rotationDegrees.toFloat())
            }

            val rotatedBitmap = Bitmap.createBitmap(
                bitmapBuffer,
                0,
                0,
                bitmapBuffer.width,
                bitmapBuffer.height,
                matrix,
                true
            )

            val mpImage = BitmapImageBuilder(
                rotatedBitmap
            ).build()

            poseLandmarkerHelper.detectAsync(
                mpImage = mpImage,
                timestampMs = frameTime,
                input = input
            )

        } catch (e: Exception) {
            Log.e(
                "FrameAnalyzer",
                "Pose analysis failed",
                e
            )
        } finally {
            image.close()
        }
    }
}
