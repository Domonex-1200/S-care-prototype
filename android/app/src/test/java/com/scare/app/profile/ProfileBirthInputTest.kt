package com.scare.app.profile

import com.scare.app.data.remote.*
import com.scare.app.presentation.my.*
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ProfileBirthInputTest {
    private val base = UserProfileResponse(1, "test@example.test", ProfileRole.ROLE_USER,
        Instant.EPOCH, Instant.EPOCH, null, null, null, null, null, ProfileStatus.ACTIVE, ProfileProvider.LOCAL)
    private fun draft(birth: String) = ProfileEditDraft("", null, "", "", birth)
    @Test fun `eight digit birth is converted to existing ISO API date`() {
        assertEquals("2000-01-01", draft("20000101").validate(base).request?.birthDate)
    }
    @Test fun `existing ISO birth remains accepted`() {
        assertEquals("2000-02-29", draft("2000-02-29").validate(base).request?.birthDate)
    }
    @Test fun `invalid calendar dates and future dates are rejected`() {
        listOf("20010229", "20001301", "20000100", "2000011", "abcd0101", "29990101").forEach {
            assertEquals(it, ProfileEditProblem.INVALID_BIRTH_DATE, draft(it).validate(base).problem)
        }
    }
    @Test fun `leap day and profile formatting work without hyphens`() {
        assertEquals(LocalDate.of(2000, 2, 29), parseBirthDateInput("20000229"))
        val dated = UserProfileResponse(1, "test@example.test", ProfileRole.ROLE_USER,
            Instant.EPOCH, Instant.EPOCH, null, null, null, null, LocalDate.of(2000, 1, 1), ProfileStatus.ACTIVE, ProfileProvider.LOCAL)
        assertEquals("20000101", ProfileEditDraft.from(dated).birthDate)
        assertFalse(ProfileEditDraft.from(dated).validate(dated).request!!.hasChanges)
    }
}
