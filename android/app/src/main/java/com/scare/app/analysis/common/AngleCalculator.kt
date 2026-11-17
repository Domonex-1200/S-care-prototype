package com.scare.app.analysis.common

import com.scare.app.pose.PosePoint
import kotlin.math.acos
import kotlin.math.sqrt

object AngleCalculator {

    fun calculateAngle(
        first: PosePoint,
        vertex: PosePoint,
        third: PosePoint,
        sourceWidth: Int,
        sourceHeight: Int
    ): Double {
        require(sourceWidth > 0) {
            "sourceWidth must be greater than 0"
        }

        require(sourceHeight > 0) {
            "sourceHeight must be greater than 0"
        }

        val firstX = first.x * sourceWidth
        val firstY = first.y * sourceHeight

        val vertexX = vertex.x * sourceWidth
        val vertexY = vertex.y * sourceHeight

        val thirdX = third.x * sourceWidth
        val thirdY = third.y * sourceHeight

        val vectorAX = (firstX - vertexX).toDouble()
        val vectorAY = (firstY - vertexY).toDouble()

        val vectorBX = (thirdX - vertexX).toDouble()
        val vectorBY = (thirdY - vertexY).toDouble()

        val magnitudeA = sqrt(
            vectorAX * vectorAX +
                    vectorAY * vectorAY
        )

        val magnitudeB = sqrt(
            vectorBX * vectorBX +
                    vectorBY * vectorBY
        )

        if (magnitudeA == 0.0 || magnitudeB == 0.0) {
            return Double.NaN
        }

        val dotProduct =
            vectorAX * vectorBX +
                    vectorAY * vectorBY

        val cosine = (
                dotProduct / (magnitudeA * magnitudeB)
                ).coerceIn(-1.0, 1.0)

        return Math.toDegrees(acos(cosine))
    }
}