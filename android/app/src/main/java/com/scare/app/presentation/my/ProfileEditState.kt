package com.scare.app.presentation.my

import com.scare.app.data.remote.*
import java.time.LocalDate

enum class ProfileEditProblem {
    NICKNAME_TOO_LONG, INVALID_HEIGHT, INVALID_WEIGHT, INVALID_BIRTH_DATE, CANNOT_CLEAR,
    VALIDATION_REJECTED, UNAUTHENTICATED, FORBIDDEN, NETWORK, INVALID_RESPONSE, SERVER, NOT_CONFIGURED
}
data class ProfileEditDraft(val nickname: String, val gender: ProfileGender?, val height: String,
    val weight: String, val birthDate: String) {
    override fun toString() = "ProfileEditDraft"
    companion object {
        fun from(profile: UserProfileResponse) = ProfileEditDraft(profile.nickname.orEmpty(), profile.gender,
            profile.height?.toString().orEmpty(), profile.weight?.toString().orEmpty(), profile.birthDate?.format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE).orEmpty())
    }
}
data class ProfileEditState(val draft: ProfileEditDraft, val saving: Boolean = false, val problem: ProfileEditProblem? = null,
    val bodyOnly: Boolean = false)
internal class ProfileEditValidation(val request: ProfileUpdateRequest? = null, val problem: ProfileEditProblem? = null)

internal fun ProfileEditDraft.validate(base: UserProfileResponse): ProfileEditValidation {
    fun invalid(problem: ProfileEditProblem) = ProfileEditValidation(problem = problem)
    if (nickname.length > 255) return invalid(ProfileEditProblem.NICKNAME_TOO_LONG)
    if ((base.nickname?.isNotBlank() == true && nickname.isBlank()) ||
        (base.height != null && height.isBlank()) || (base.weight != null && weight.isBlank()) ||
        (base.birthDate != null && birthDate.isBlank()) || (base.gender != null && gender == null))
        return invalid(ProfileEditProblem.CANNOT_CLEAR)
    val h = height.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()
    if (height.isNotBlank() && (h == null || !h.isFinite() || h <= 0)) return invalid(ProfileEditProblem.INVALID_HEIGHT)
    val w = weight.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()
    if (weight.isNotBlank() && (w == null || !w.isFinite() || w <= 0)) return invalid(ProfileEditProblem.INVALID_WEIGHT)
    val birth = if (birthDate.isBlank()) null else try { parseBirthDateInput(birthDate) }
        catch (_: java.time.DateTimeException) { return invalid(ProfileEditProblem.INVALID_BIRTH_DATE) }
    if (birth?.isAfter(LocalDate.now()) == true) return invalid(ProfileEditProblem.INVALID_BIRTH_DATE)
    return ProfileEditValidation(ProfileUpdateRequest(
        nickname.takeIf { it.isNotBlank() && it != base.nickname },
        gender.takeIf { it != base.gender }, h.takeIf { it != base.height }, w.takeIf { it != base.weight },
        birth?.takeIf { it != base.birthDate }?.toString()))
}

internal fun parseBirthDateInput(value: String): LocalDate = if (value.matches(Regex("[0-9]{8}")))
    LocalDate.parse(value, java.time.format.DateTimeFormatter.BASIC_ISO_DATE) else LocalDate.parse(value)
