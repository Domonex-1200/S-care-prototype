package com.scare.app.camera

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark
import kotlin.math.max

private val BODY_CONNECTIONS = listOf(
    PoseLandmark.LEFT_SHOULDER to PoseLandmark.RIGHT_SHOULDER,

    PoseLandmark.LEFT_SHOULDER to PoseLandmark.LEFT_ELBOW,
    PoseLandmark.LEFT_ELBOW to PoseLandmark.LEFT_WRIST,

    PoseLandmark.RIGHT_SHOULDER to PoseLandmark.RIGHT_ELBOW,
    PoseLandmark.RIGHT_ELBOW to PoseLandmark.RIGHT_WRIST,

    PoseLandmark.LEFT_SHOULDER to PoseLandmark.LEFT_HIP,
    PoseLandmark.RIGHT_SHOULDER to PoseLandmark.RIGHT_HIP,
    PoseLandmark.LEFT_HIP to PoseLandmark.RIGHT_HIP,

    PoseLandmark.LEFT_HIP to PoseLandmark.LEFT_KNEE,
    PoseLandmark.LEFT_KNEE to PoseLandmark.LEFT_ANKLE,

    PoseLandmark.RIGHT_HIP to PoseLandmark.RIGHT_KNEE,
    PoseLandmark.RIGHT_KNEE to PoseLandmark.RIGHT_ANKLE,

    PoseLandmark.LEFT_ANKLE to PoseLandmark.LEFT_HEEL,
    PoseLandmark.LEFT_HEEL to PoseLandmark.LEFT_FOOT_INDEX,

    PoseLandmark.RIGHT_ANKLE to PoseLandmark.RIGHT_HEEL,
    PoseLandmark.RIGHT_HEEL to PoseLandmark.RIGHT_FOOT_INDEX
)

private val BODY_LANDMARKS =
    BODY_CONNECTIONS
        .flatMap { listOf(it.first, it.second) }
        .toSet()

@Composable
fun PoseOverlay(
    frame: PoseFrame?,
    modifier: Modifier = Modifier,
    mirrored: Boolean = false
) {
    Canvas(modifier = modifier) {

        if (
            frame == null ||
            frame.points.isEmpty() ||
            frame.sourceWidth <= 0 ||
            frame.sourceHeight <= 0
        ) {
            return@Canvas
        }

        val scaleFactor = max(
            size.width / frame.sourceWidth.toFloat(),
            size.height / frame.sourceHeight.toFloat()
        )

        val scaledWidth =
            frame.sourceWidth * scaleFactor

        val scaledHeight =
            frame.sourceHeight * scaleFactor

        val offsetX =
            (size.width - scaledWidth) / 2f

        val offsetY =
            (size.height - scaledHeight) / 2f

        BODY_CONNECTIONS.forEach { (startLandmark, endLandmark) ->

            val startPoint =
                frame.points[startLandmark]
                    ?: return@forEach

            val endPoint =
                frame.points[endLandmark]
                    ?: return@forEach

            val startX =
                startPoint.x *
                        frame.sourceWidth *
                        scaleFactor +
                        offsetX

            val startY =
                startPoint.y *
                        frame.sourceHeight *
                        scaleFactor +
                        offsetY

            val endX =
                endPoint.x *
                        frame.sourceWidth *
                        scaleFactor +
                        offsetX

            val endY =
                endPoint.y *
                        frame.sourceHeight *
                        scaleFactor +
                        offsetY

            drawLine(
                color = Color.Green,
                start = Offset(if (mirrored) size.width - startX else startX, startY),
                end = Offset(if (mirrored) size.width - endX else endX, endY),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        BODY_LANDMARKS.forEach { landmark ->

            val point =
                frame.points[landmark]
                    ?: return@forEach

            val x =
                point.x *
                        frame.sourceWidth *
                        scaleFactor +
                        offsetX

            val y =
                point.y *
                        frame.sourceHeight *
                        scaleFactor +
                        offsetY

            drawCircle(
                color = Color.Green,
                radius = 2.dp.toPx(),
                center = Offset(if (mirrored) size.width - x else x, y)
            )
        }
    }
}
