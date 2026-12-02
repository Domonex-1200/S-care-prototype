package com.scare.app.data.repository

import com.google.gson.Gson
import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.data.remote.UserApiTransport
import com.scare.app.data.remote.recordIo
import com.scare.app.nutrition.MealDiary
import java.io.IOException
import java.util.UUID

internal data class MealDiarySnapshot(val revision: Long, val diary: MealDiary)
internal class MealDiaryRequestFailed(val status: Int) : IOException()

class MealDiaryRepository(private val transport: UserApiTransport, private val session: InMemoryAuthSession) {
    private val gson = Gson()
    private class SaveRequest(val revision: Long, val diary: MealDiary)
    private class ImportRequest(val importId: String, val diary: MealDiary)

    internal suspend fun get(revision: Long) = request(revision, "GET")

    internal suspend fun save(revision: Long, baseRevision: Long, diary: MealDiary) =
        request(revision, "PUT", body = gson.toJson(SaveRequest(baseRevision, diary)))

    internal suspend fun importExisting(revision: Long, id: UUID, diary: MealDiary) =
        request(revision, "POST", "/import", gson.toJson(ImportRequest(id.toString(), diary)))

    private suspend fun request(revision: Long, method: String, suffix: String = "", body: String? = null): MealDiarySnapshot =
        recordIo {
            val token = session.accessToken() ?: throw MealDiaryRequestFailed(401)
            if (session.authContextRevision.value != revision) throw MealDiaryRequestFailed(401)
            val response = transport.mealDiary(method, suffix, token, body)
            if (session.authContextRevision.value != revision) throw MealDiaryRequestFailed(401)
            if (response.status != 200) throw MealDiaryRequestFailed(response.status)
            val result = requireNotNull(gson.fromJson(response.body, MealDiarySnapshot::class.java))
            require(result.revision >= 0 && result.diary.entries.all { it.valid })
            result
        }
}
