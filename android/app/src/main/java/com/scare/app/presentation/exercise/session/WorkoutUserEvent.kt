package com.scare.app.presentation.exercise.session

/** User intents only. Server save decisions have a separate entry point. */
enum class WorkoutUserEvent {
    START,
    PAUSE,
    RESUME,
    REQUEST_EXIT,
    CONTINUE_WORKOUT,
    SAVE_AND_EXIT,
    CONFIRM_REST_EXIT,
    REQUEST_DISCARD,
    CANCEL_DISCARD,
    CONFIRM_DISCARD,
    START_NEXT_SET,
    START_NEXT_SET_AUTOMATICALLY,
    RETRY_SAVE,
    RETURN_TO_WORKOUT,
    CAMERA_CHANGED
}
