package com.scare.app.pose

import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.components.containers.Landmark
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult
import java.util.Optional
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PoseFrameMapperTest {

    @Test
    fun `mapper preserves timestamp source size and landmark values`() {
        val landmarks = MutableList(33) {
            NormalizedLandmark.create(
                0.1f,
                0.2f,
                -0.1f
            )
        }

        landmarks[11] = NormalizedLandmark.create(
            0.25f,
            0.30f,
            -0.10f,
            Optional.of(0.95f),
            Optional.of(0.98f)
        )

        val result = poseResult(
            landmarks = listOf(landmarks),
            timestampMs = 1234L
        )

        val frame = PoseFrameMapper.map(
            result = result,
            sourceWidth = 480,
            sourceHeight = 640
        )

        assertEquals(1234L, frame.timestampMs)
        assertEquals(480, frame.sourceWidth)
        assertEquals(640, frame.sourceHeight)
        assertEquals(33, frame.points.size)

        val leftShoulder =
            frame.points[PoseLandmark.LEFT_SHOULDER]

        requireNotNull(leftShoulder)

        assertEquals(0.25f, leftShoulder.x)
        assertEquals(0.30f, leftShoulder.y)
        assertEquals(-0.10f, leftShoulder.z)
        assertEquals(0.95f, leftShoulder.visibility)
        assertEquals(0.98f, leftShoulder.presence)
    }

    @Test
    fun `mapper keeps null confidence when confidence is absent`() {
        val landmarks = MutableList(33) {
            NormalizedLandmark.create(
                0.1f,
                0.2f,
                -0.1f
            )
        }

        val result = poseResult(
            landmarks = listOf(landmarks),
            timestampMs = 2000L
        )

        val frame = PoseFrameMapper.map(
            result = result,
            sourceWidth = 480,
            sourceHeight = 640
        )

        val nose =
            frame.points[PoseLandmark.NOSE]

        requireNotNull(nose)

        assertNull(nose.visibility)
        assertNull(nose.presence)
    }

    @Test
    fun `mapper represents no detected pose with empty points`() {
        val result = poseResult(
            landmarks = emptyList(),
            timestampMs = 3000L
        )

        val frame = PoseFrameMapper.map(
            result = result,
            sourceWidth = 640,
            sourceHeight = 480
        )

        assertEquals(3000L, frame.timestampMs)
        assertEquals(640, frame.sourceWidth)
        assertEquals(480, frame.sourceHeight)
        assertTrue(frame.points.isEmpty())
    }

    private fun poseResult(
        landmarks: List<List<NormalizedLandmark>>,
        timestampMs: Long
    ): PoseLandmarkerResult {
        return object : PoseLandmarkerResult() {

            override fun landmarks():
                    List<List<NormalizedLandmark>> {
                return landmarks
            }

            override fun worldLandmarks():
                    List<List<Landmark>> {
                return emptyList()
            }

            override fun segmentationMasks():
                    Optional<List<MPImage>> {
                return Optional.empty()
            }

            override fun timestampMs(): Long {
                return timestampMs
            }
        }
    }
}