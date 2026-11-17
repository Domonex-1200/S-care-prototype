package com.scare.app.data

import com.scare.app.data.mapper.RecordSaveSnapshot
import com.scare.app.data.remote.*
import com.scare.app.data.repository.*
import com.scare.app.session.SessionTestFixture
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.SocketTimeoutException

/** HTTP connection seam: checks the real platform adapter without an external server or token. */
class ApiClientTest {
    private class Connection(url: URL, private val status: Int, private val text: String,
        private val timeout: Boolean = false) : HttpURLConnection(url) {
        val output = ByteArrayOutputStream()
        var disconnected = false
        override fun connect() {}
        override fun disconnect() { disconnected = true }
        override fun usingProxy() = false
        override fun getOutputStream() = output
        override fun getResponseCode(): Int {
            if (timeout) throw SocketTimeoutException()
            return status
        }
        override fun getInputStream() = ByteArrayInputStream(text.toByteArray())
        override fun getErrorStream() = ByteArrayInputStream(text.toByteArray())
    }
    @Test fun `post carries bearer stable candidate utf8 json and disconnects`() {
        val connection = Connection(URL("https://backend.test/api/v1/exercise-records"), 409,
            """{"code":"EXERCISE_RECORD_IDEMPOTENCY_CONFLICT"}""")
        val client = ApiClient("https://backend.test", connectionFactory = {
            assertEquals(connection.url, it); connection
        })
        val response = client.execute("POST", "/api/v1/exercise-records", "test-only", "candidate-A", """{"exerciseType":"SQUAT"}""")
        assertEquals(409, response.status)
        assertEquals("Bearer test-only", connection.getRequestProperty("Authorization"))
        assertEquals("candidate-A", connection.getRequestProperty("X-Candidate-Id"))
        assertEquals("POST", connection.requestMethod)
        assertFalse(connection.instanceFollowRedirects)
        assertEquals("""{"exerciseType":"SQUAT"}""", connection.output.toString("UTF-8"))
        assertTrue(connection.disconnected)
    }
    @Test fun `timeout closes connection and is outcome unknown off caller thread`() = runBlocking {
        val ownerThread = Thread.currentThread()
        var executionThread: Thread? = null
        val connection = Connection(URL("https://backend.test"), 201, "", timeout = true)
        val client = ApiClient("https://backend.test", connectionFactory = {
            executionThread = Thread.currentThread(); connection
        })
        val f = SessionTestFixture(); f.start(); f.save()
        val repository = ExerciseRecordRepository(ExerciseRecordApi(client), AccessTokenProvider { "test-only" })
        val result = repository.createRecord(RecordSaveSnapshot.from(checkNotNull(f.state.saveCandidate)))
        assertTrue(result is RecordSaveResult.OutcomeUnknown)
        assertNotSame(ownerThread, executionThread)
        assertTrue(connection.disconnected)
    }
    @Test fun `redirect response is returned without following location`() {
        val connection = Connection(URL("https://backend.test"), 302, "")
        val client = ApiClient("https://backend.test", connectionFactory = { connection })
        assertEquals(302, client.execute("GET", "/api/v1/exercise-records", "test-only", null, null).status)
        assertFalse(connection.instanceFollowRedirects)
        assertTrue(connection.disconnected)
    }
}
