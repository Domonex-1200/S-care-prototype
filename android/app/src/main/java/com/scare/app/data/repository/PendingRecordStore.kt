package com.scare.app.data.repository

import com.google.gson.Gson
import com.scare.app.data.mapper.RecordSaveSnapshot
import com.scare.app.data.remote.ExerciseRecordCreateRequest
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** App-private, no-backup outbox. Contains summaries only; never tokens, video or frame streams. */
class PendingRecordStore(private val directory: File) {
    private class Entry(val account: String, val candidateId: String, val request: ExerciseRecordCreateRequest)
    private val gson = Gson()
    private fun key(id: String) = java.security.MessageDigest.getInstance("SHA-256").digest(id.toByteArray())
        .joinToString("") { "%02x".format(it) }
    @Synchronized fun put(account: String, snapshot: RecordSaveSnapshot) {
        require(account.matches(Regex("[a-f0-9]{64}")))
        check(directory.isDirectory || directory.mkdirs())
        val target = File(directory, "$account-${key(snapshot.candidateId)}.json")
        if (target.exists()) {
            val old = gson.fromJson(target.readText(), Entry::class.java)
            require(old.account == account && old.request == snapshot.request)
            return
        }
        val temporary = File.createTempFile("pending-", ".tmp", directory)
        try {
            java.io.FileOutputStream(temporary).use {
                it.write(gson.toJson(Entry(account, snapshot.candidateId, snapshot.request)).toByteArray(Charsets.UTF_8))
                it.fd.sync()
            }
            try { Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE) }
            catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), target.toPath())
            }
        } finally { temporary.delete() }
    }
    @Synchronized fun first(account: String): RecordSaveSnapshot? = directory.listFiles()
        ?.filter { it.name.startsWith("$account-") && it.extension == "json" }
        ?.sortedBy { it.name }?.firstNotNullOfOrNull { file ->
            try {
                val entry = gson.fromJson(file.readText(), Entry::class.java)
                require(entry.account == account)
                RecordSaveSnapshot.restore(entry.candidateId, entry.request)
            } catch (_: java.io.IOException) {
                null
            } catch (_: RuntimeException) {
                null
            }
        }
    @Synchronized fun remove(account: String, candidateId: String) {
        val file = File(directory, "$account-${key(candidateId)}.json")
        check(!file.exists() || file.delete())
    }
}
