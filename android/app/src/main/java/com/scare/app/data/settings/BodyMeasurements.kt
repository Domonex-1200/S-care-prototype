package com.scare.app.data.settings

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import java.io.File
import java.io.FileNotFoundException
import java.time.LocalDate

internal data class BodyMeasurement(
    val date: LocalDate,
    val weight: Double?,
    val muscle: Double?,
    val fat: Double?
) {
    fun isValid(today: LocalDate): Boolean = date <= today &&
        listOfNotNull(weight, muscle, fat).isNotEmpty() &&
        (weight == null || weight > 0 && weight <= 1000) &&
        (muscle == null || muscle > 0 && muscle <= 1000) &&
        (fat == null || fat >= 0 && fat <= 100)
}

/** Reads records left on the device by V3.2 for explicit import. */
internal class LegacyBodyMeasurementStore(context: Context, accountId: Long) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "body-measurements-$accountId.json"))
    private val importMarker = File(context.noBackupFilesDir, "body-measurements-$accountId.imported")

    fun read(): List<BodyMeasurement> {
        if (importMarker.isFile) return emptyList()
        val contents = try { file.readFully() } catch (_: FileNotFoundException) { return emptyList() }
        val array = JSONArray(contents.toString(Charsets.UTF_8))
        return List(array.length()) { index ->
            val row = array.getJSONObject(index)
            fun number(key: String) = if (row.isNull(key)) null else row.getDouble(key)
            BodyMeasurement(LocalDate.parse(row.getString("date")), number("weight"), number("muscle"), number("fat"))
        }.sortedBy { it.date }
    }

    fun markImported() { importMarker.createNewFile() }
}
