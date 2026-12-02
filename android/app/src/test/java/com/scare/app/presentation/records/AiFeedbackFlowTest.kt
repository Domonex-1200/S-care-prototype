package com.scare.app.presentation.records

import com.google.gson.JsonParser
import com.scare.app.data.remote.*
import com.scare.app.data.repository.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AiFeedbackFlowTest {
    private fun consent(enabled: Boolean) = ApiResponse(200,
        """{"enabled":$enabled,"generation":1,"policyVersion":"exercise-feedback-v1","available":true,"model":"gpt-6-sol"}""")
    private fun evaluation(status: String, id: Long = 17) = ApiResponse(200, """{
        "recordId":$id,"evaluationStatus":"$status","aiStatus":"${if (status == "READY") "READY" else if (status == "CONSENT_REQUIRED") "NO_CONSENT" else "PENDING"}",
        "summary":"측정값 기반 운동 팁","feedback":${if (status == "READY") """[{"kind":"COACHING","message":"1세트 1회차 무릎 각도 90°. 천천히 움직여 보세요."}]""" else "[]"},
        "approval":"NOT_SCORED","score":null,"model":"gpt-6-sol"} """)
    private fun repo(users: UserApiTransport, records: ApiTransport, token: () -> String? = { "access" }) =
        AiFeedbackRepository(AiFeedbackApi(users, records), AccessTokenProvider(token))
    private fun users(initial: Boolean, onUpdate: (Boolean) -> Unit = {}) = object : UserApiTransport {
        var enabled = initial
        override fun getMe(token: String) = error("unused")
        override fun getAiConsent(token: String) = consent(enabled)
        override fun putAiConsent(token: String, body: String): ApiResponse {
            val request = JsonParser.parseString(body).asJsonObject
            assertEquals("exercise-feedback-v1", request.get("policyVersion").asString)
            enabled = request.get("enabled").asBoolean; onUpdate(enabled); return consent(enabled)
        }
    }
    private suspend fun waitUntil(predicate: () -> Boolean) { withTimeout(5000) { while (!predicate()) delay(1) } }

    @Test fun consentThenGenerationPollsAndDisplaysPersistedFeedbackWithoutInventingScore() = runBlocking {
        var granted = false; var posts = 0
        val repository = repo(users(false) { granted = it }, ApiTransport { method, path, token, candidate, body ->
            assertEquals("/api/v1/exercise-records/17/pose-evaluation", path)
            assertEquals("access", token); assertNull(candidate)
            if (method == "POST") { assertTrue(granted); assertEquals("{}", body); posts++; evaluation("RUNNING") }
            else evaluation(if (posts > 0) "READY" else "CONSENT_REQUIRED")
        })
        val vm = AiFeedbackViewModel(repository, this, 1)
        vm.open(17); waitUntil { !vm.state.value.loading }
        assertFalse(vm.state.value.consent!!.enabled); assertEquals(0, posts)
        vm.consentAndGenerate(); waitUntil { !vm.state.value.loading }
        assertEquals(1, posts); assertEquals("READY", vm.state.value.evaluation!!.aiStatus)
        assertNull(vm.state.value.evaluation!!.pilotScore)
        assertTrue(vm.state.value.evaluation!!.feedback.single().message.contains("90°"))
        vm.leave()
    }

    @Test fun resultShowsReferenceScoreEvenWhenConsentIsUnavailable() = runBlocking {
        val transport = object : UserApiTransport {
            override fun getMe(token: String) = error("unused")
            override fun getAiConsent(token: String) = ApiResponse(503, "")
        }
        var posts = 0
        val repository = repo(transport, ApiTransport { method, _, _, _, _ ->
            if (method == "POST") posts++
            evaluation("CONSENT_REQUIRED").let { response ->
                ApiResponse(200, response.body.replace("\"NOT_SCORED\",\"score\":null", "\"UNAPPROVED_PILOT\",\"score\":91"))
            }
        })
        val vm = AiFeedbackViewModel(repository, this, 1)
        vm.open(17, generateOnCompletion = true)
        waitUntil { !vm.state.value.loading }
        assertEquals(91, vm.state.value.evaluation?.pilotScore)
        assertEquals(0, posts)
        vm.leave()
    }

    @Test fun completedWorkoutShowsMeasuredRepScoresAndAutomaticallyRequestsConsentedFeedback() = runBlocking {
        val set = """"sets":[{"setNumber":1,"acceptedRepetitions":3,"evaluatedRepetitions":2,"score":85,
            "evaluatedRepetitionNumbers":[1,2],"repetitionScores":[{"repetitionNumber":1,"score":100},{"repetitionNumber":2,"score":70}],
            "evidence":[{"evidenceId":"s1-r2-lowest-KNEE","repetitionNumber":2,"sample":"lowest","metric":"KNEE",
              "observedDeg":118,"status":"NOT_MET","score":40,"referenceMinDeg":65,"referenceMaxDeg":100}]}]"""
        var posts = 0
        val repository = repo(users(true), ApiTransport { method, _, _, _, _ ->
            if (method == "POST") {
                posts++
                evaluation("QUEUED")
            } else {
                val response = evaluation(if (posts == 0) "CONSENT_REQUIRED" else "READY")
                ApiResponse(200, response.body.trimEnd().dropLast(1) + "," + set + "}")
            }
        })
        val vm = AiFeedbackViewModel(repository, this, 1)
        vm.open(17, generateOnCompletion = true)
        waitUntil { !vm.state.value.loading }
        assertEquals(1, posts)
        val result = checkNotNull(vm.state.value.evaluation)
        assertEquals("READY", result.aiStatus)
        assertEquals(mapOf(1 to 100.0, 2 to 70.0), result.sets.single().repetitionScores)
        assertEquals(100.0, result.sets.single().evidence.single().referenceMaxDeg)
        vm.leave()
    }
    @Test fun revocationRemainsAvailableDuringPollingAndClearsFeedback() = runBlocking {
        var revoked = false
        val vm = AiFeedbackViewModel(repo(users(true) { revoked = !it }, ApiTransport { _, _, _, _, _ -> evaluation("RUNNING") }), this, 10)
        vm.open(17); waitUntil { vm.state.value.evaluation?.pending == true }
        assertTrue(vm.state.value.loading)
        vm.revoke(); waitUntil { !vm.state.value.loading }
        assertTrue(revoked); assertFalse(vm.state.value.consent!!.enabled)
        assertNull(vm.state.value.evaluation)
        vm.leave()
    }
    @Test fun closingDetailDiscardsAnInFlightResponse() = runBlocking {
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        val vm = AiFeedbackViewModel(repo(users(true), ApiTransport { _, _, _, _, _ ->
            entered.countDown(); check(release.await(5, TimeUnit.SECONDS)); evaluation("READY")
        }), this, 1)
        try {
            vm.open(17); yield()
            withContext(Dispatchers.IO) { check(entered.await(5, TimeUnit.SECONDS)) }
            vm.leave(); release.countDown(); delay(20)
            assertNull(vm.state.value.recordId); assertNull(vm.state.value.evaluation)
        } finally { release.countDown(); vm.leave() }
    }
    @Test fun accountChangeCannotPublishOldConsentOrRequestFeedback() = runBlocking {
        var currentToken = "account-A"; var calls = 0
        val users = object : UserApiTransport {
            override fun getMe(token: String) = error("unused")
            override fun getAiConsent(token: String): ApiResponse { currentToken = "account-B"; return consent(true) }
        }
        val vm = AiFeedbackViewModel(repo(users, ApiTransport { _, _, _, _, _ -> calls++; evaluation("READY") }) { currentToken }, this)
        vm.open(17); waitUntil { !vm.state.value.loading }
        assertEquals(401, vm.state.value.problem!!.status); assertNull(vm.state.value.consent); assertEquals(0, calls)
        vm.leave()
    }
    @Test fun wrongRecordAndMalformedResponsesAreNotDisplayedAsSuccessfulAi() = runBlocking {
        val api = AiFeedbackApi(users(true), ApiTransport { _, _, _, _, _ -> evaluation("READY", 99) })
        val repository = AiFeedbackRepository(api, AccessTokenProvider { "access" })
        assertEquals(AiFeedbackResult.Failure(code = "INVALID_RESPONSE"), repository.evaluation(17))
        listOf("{}", "null", "[]", """{"enabled":"true"}""").forEach { body ->
            assertThrows(RuntimeException::class.java) { api.parseConsent(body) }
        }
    }
    @Test fun configurationAndRequestLimitAreExplicitFailureStates() = runBlocking {
        val repository = repo(users(true), ApiTransport { _, _, _, _, _ -> ApiResponse(429, """{"code":"AI_RETRY_TOO_SOON"}""") })
        assertEquals(AiFeedbackResult.Failure(429, "AI_RETRY_TOO_SOON"), repository.evaluation(17, true))
        assertEquals(AiFeedbackResult.Failure(code = "NOT_CONFIGURED"), AiFeedbackRepository(null, AccessTokenProvider { "access" }).consent())
    }
    @Test fun legacyRecordWithoutMeasurementsIsShownAsNotApplicable() = runBlocking {
        val repository = repo(users(true), ApiTransport { _, _, _, _, _ -> ApiResponse(200, """{
            "recordId":17,"evaluationStatus":"NOT_APPLICABLE","aiStatus":"NOT_APPLICABLE",
            "summary":"관절 측정값이 없어요.","feedback":[],"approval":null,"score":null,"model":null} """) })
        val result = repository.evaluation(17) as AiFeedbackResult.Content
        assertEquals("NOT_APPLICABLE", result.value.status)
        assertNull(result.value.pilotScore); assertNull(result.value.model); assertFalse(result.value.pending)
    }
}
