package com.tripphoto.app

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 촬영 한 건: 근경 + 원경 사진, 위치, 메모 */
data class Record(
    val id: String,
    val time: Long,
    val lat: Double?,
    val lng: Double?,
    val accuracy: Float?,
    val address: String,
    val note: String,
    val nearPath: String,
    val farPath: String?,
) {
    val hasLocation get() = lat != null && lng != null
    val day: String get() = DAY.format(Date(time))
    val timeText: String get() = TIME.format(Date(time))
    val dateTimeText: String get() = DATETIME.format(Date(time))

    fun toJson() = JSONObject().apply {
        put("id", id); put("time", time)
        put("lat", lat ?: JSONObject.NULL); put("lng", lng ?: JSONObject.NULL)
        put("accuracy", accuracy?.toDouble() ?: JSONObject.NULL)
        put("address", address); put("note", note)
        put("nearPath", nearPath); put("farPath", farPath ?: JSONObject.NULL)
    }

    companion object {
        private val DAY = SimpleDateFormat("yyyy-MM-dd", Locale.KOREA)
        private val TIME = SimpleDateFormat("HH:mm", Locale.KOREA)
        private val DATETIME = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA)

        fun fromJson(o: JSONObject) = Record(
            id = o.getString("id"),
            time = o.getLong("time"),
            lat = if (o.isNull("lat")) null else o.getDouble("lat"),
            lng = if (o.isNull("lng")) null else o.getDouble("lng"),
            accuracy = if (o.isNull("accuracy")) null else o.getDouble("accuracy").toFloat(),
            address = o.optString("address"),
            note = o.optString("note"),
            nearPath = o.getString("nearPath"),
            farPath = if (o.isNull("farPath")) null else o.getString("farPath"),
        )
    }
}

/** 기록을 앱 내부 저장소(JSON 파일)에 보관. 인터넷 없이 동작. */
class RecordRepository private constructor(context: Context) {
    val photoDir = File(context.filesDir, "photos").apply { mkdirs() }
    private val file = File(context.filesDir, "records.json")
    private val _records = MutableStateFlow(load())
    val records: StateFlow<List<Record>> = _records

    fun newPhotoFile(kind: String): File =
        File(photoDir, "${kind}_${System.currentTimeMillis()}.jpg")

    fun get(id: String): Record? = _records.value.find { it.id == id }

    @Synchronized
    fun upsert(r: Record) {
        _records.value = (_records.value.filter { it.id != r.id } + r).sortedBy { it.time }
        save()
    }

    @Synchronized
    fun delete(id: String) {
        val r = get(id) ?: return
        File(r.nearPath).delete()
        r.farPath?.let { File(it).delete() }
        _records.value = _records.value.filter { it.id != id }
        save()
    }

    private fun load(): List<Record> = try {
        if (!file.exists()) emptyList() else {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { Record.fromJson(arr.getJSONObject(it)) }.sortedBy { it.time }
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun save() {
        val arr = JSONArray().apply { _records.value.forEach { put(it.toJson()) } }
        val tmp = File(file.parentFile, "records.json.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(file)
    }

    companion object {
        @Volatile private var instance: RecordRepository? = null
        fun get(context: Context): RecordRepository =
            instance ?: synchronized(this) {
                instance ?: RecordRepository(context.applicationContext).also { instance = it }
            }
    }
}
