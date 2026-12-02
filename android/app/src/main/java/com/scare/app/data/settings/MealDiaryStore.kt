package com.scare.app.data.settings

import android.content.Context
import android.util.AtomicFile
import com.google.gson.Gson
import com.scare.app.nutrition.MealDiary
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reads the device diary created by 3.8.15 until the server confirms its import. */
internal class LegacyMealDiaryStore(context: Context, accountId: Long) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "meal-diary-$accountId.json"))
    private val marker = File(context.noBackupFilesDir, "meal-diary-$accountId.imported")

    suspend fun readPending(): Pair<UUID, MealDiary>? = withContext(Dispatchers.IO) {
        if (marker.isFile) return@withContext null
        val data = try { file.readFully() } catch (_: FileNotFoundException) { return@withContext null }
        val diary = requireNotNull(Gson().fromJson(data.toString(Charsets.UTF_8), MealDiary::class.java))
        require(diary.entries.all { it.valid })
        // Identical source bytes always use the same import ID, even after an interrupted upload.
        UUID.nameUUIDFromBytes(data) to diary
    }

    suspend fun confirmImport(): Unit = withContext(Dispatchers.IO) {
        if (!marker.createNewFile() && !marker.isFile) throw java.io.IOException("Could not mark meal diary import")
    }
}
