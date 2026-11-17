package com.scare.app.analysis.common

import com.scare.app.pose.PoseFrame

interface ExerciseAnalyzer {

    val exerciseType: ExerciseType

    fun analyze(
        frame: PoseFrame
    ): FrameAnalysisResult

    fun reset()
}