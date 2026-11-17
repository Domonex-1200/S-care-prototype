package com.scare.app.data.remote

import com.google.gson.JsonObject

/** Session summaries and selected angles only; never camera frames or landmark sequences. */
data class ExerciseRecordCreateRequest(
    val exerciseType: String, val startedAt: String, val endedAt: String,
    val durationMs: Long, val repetitionCount: Int?, val holdDurationMs: Long?,
    val score: Int? = null, val feedbackCodes: List<String> = emptyList(),
    val sessionDetails: ExerciseSessionDetailsDto? = null,
    val poseMeasurements: JsonObject? = null
)
data class ExerciseRecordResponse(
    val recordId: Long, val exerciseType: String, val startedAt: String, val endedAt: String,
    val durationMs: Long, val repetitionCount: Int?, val holdDurationMs: Long?,
    val score: Int?, val feedbackCodes: List<String>?, val createdAt: String,
    val sessionDetails: ExerciseSessionDetailsDto? = null,
    val poseMeasurements: JsonObject? = null
)

data class ExerciseSessionDetailsDto(val schemaVersion: Int, val goal: RecordGoalDto?,
    val sets: List<RecordSetDto>?, val endReason: String?)
data class RecordGoalDto(val setCount: Int, val repetitionsPerSet: Int?, val holdDurationMsPerSet: Long?)
data class RecordSetDto(val setNumber: Int, val status: String, val repetitionCount: Int?, val holdDurationMs: Long?)
data class ExerciseRecordPageResponse(val content: List<ExerciseRecordResponse>,
    val page: Int, val size: Int, val totalElements: Long, val totalPages: Int)
data class ApiErrorResponse(val code: String)
