package com.scare.app.data.repository

import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.data.remote.ApiResponse
import com.scare.app.data.remote.TokenResponse
import com.scare.app.data.remote.UserApiTransport
import com.scare.app.data.settings.BodyMeasurement
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class BodyMeasurementRepositoryTest {
    private val day = LocalDate.of(2025, 1, 10)
    private val value = BodyMeasurement(day, 72.4, null, 23.0)
    private val response = """{"date":"2025-01-10","weightKg":72.4,"muscleKg":null,"bodyFatPercent":23}"""

    @Test fun sendsNullableValuesAndReadsTheSavedResult() = runBlocking {
        val session = session()
        val api = object : UserApiTransport {
            override fun getMe(token: String) = error("unused")
            override fun bodyMeasurements(method: String, suffix: String, token: String, body: String?): ApiResponse {
                assertEquals("access-a", token)
                return when (method) {
                    "GET" -> ApiResponse(200, "[$response]")
                    "POST" -> {
                        assertEquals("", suffix)
                        val json = com.google.gson.JsonParser.parseString(body).asJsonObject
                        assertEquals("2025-01-10", json["date"].asString)
                        assertTrue(json["muscleKg"].isJsonNull)
                        ApiResponse(201, response)
                    }
                    else -> error("unexpected request")
                }
            }
        }
        val repository = BodyMeasurementRepository(api, session)
        val revision = session.authContextRevision.value
        assertEquals(value, repository.save(revision, null, value))
        assertEquals(listOf(value), repository.list(revision))
    }

    @Test fun anOldScreenCannotSendAnImportAfterTheAccountChanges() = runBlocking {
        val session = session()
        val revision = session.authContextRevision.value
        session.activate(TokenResponse("access-b", "refresh-b", "Bearer"))
        val repository = BodyMeasurementRepository(UserApiTransport { error("unused") }, session)
        val failure = try {
            repository.importExisting(revision, listOf(value))
            fail("Expected an account mismatch")
            error("unreachable")
        } catch (error: BodyMeasurementRequestFailed) {
            error
        }
        assertEquals(401, failure.status)
    }

    private fun session() = InMemoryAuthSession().apply { activate(TokenResponse("access-a", "refresh-a", "Bearer")) }
}
