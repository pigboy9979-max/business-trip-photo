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

/** 사진 위 화살표 하나. 좌표는 사진 크기 기준 0~1 (꼬리 x1,y1 → 머리 x2,y2) */
data class Arrow(val x1: Float, val y1: Float, val x2: Float, val y2: Float) {
    fun toJson() = JSONArray().apply { put(x1.toDouble()); put(y1.toDouble()); put(x2.toDouble()); put(y2.toDouble()) }

    companion object {
        fun listToJson(list: List<Arrow>) = JSONArray().apply { list.forEach { put(it.toJson()) } }
        fun listFromJson(a: JSONArray?): List<Arrow> =
            if (a == null) emptyList() else (0 until a.length()).mapNotNull { i ->
                a.optJSONArray(i)?.let {
                    Arrow(it.optDouble(0).toFloat(), it.optDouble(1).toFloat(), it.optDouble(2).toFloat(), it.optDouble(3).toFloat())
                }
            }
    }
}

/** 거리 표시 하나: 양끝 세모 화살표 직선 + 직접 입력한 라벨(예: 약 5m). 좌표는 0~1 */
data class Measure(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val label: String) {
    fun toJson() = JSONObject().apply {
        put("x1", x1.toDouble()); put("y1", y1.toDouble()); put("x2", x2.toDouble()); put("y2", y2.toDouble())
        put("label", label)
    }

    companion object {
        fun listToJson(list: List<Measure>) = JSONArray().apply { list.forEach { put(it.toJson()) } }
        fun listFromJson(a: JSONArray?): List<Measure> =
            if (a == null) emptyList() else (0 until a.length()).mapNotNull { i ->
                a.optJSONObject(i)?.let {
                    Measure(
                        it.optDouble("x1").toFloat(), it.optDouble("y1").toFloat(),
                        it.optDouble("x2").toFloat(), it.optDouble("y2").toFloat(), it.optString("label"),
                    )
                }
            }
    }
}

/** 작업 항목 키워드 (묶음별, 표시 순서대로) */
object WorkItems {
    val groups: List<Pair<String, List<String>>> = listOf(
        "노면" to listOf("포트홀 보수", "노면 정비", "차선 도색"),
        "시설물" to listOf("볼라드 보수", "펜스 보수", "반사경 보수"),
        "환경안전" to listOf("제초", "위험수목 제거", "낙하물 제거"),
        "배수" to listOf("물고임 해소", "빗물받이 청소"),
    )
    val all: List<String> = groups.flatMap { it.second }

    /** 선택한 키워드(목록 순서) + 기타 직접 입력을 " · "로 이어 제목을 만듦 */
    fun title(selected: Collection<String>, custom: String): String =
        (all.filter { it in selected } + listOf(custom.trim()).filter { it.isNotBlank() }).joinToString(" · ")
}

/** 촬영 한 건: 근경 + 원경 사진, 위치, 작업 항목·메모 */
data class Record(
    val id: String,
    val time: Long,
    val lat: Double?,
    val lng: Double?,
    val accuracy: Float?,
    val address: String,
    /** 제목 (작업 항목을 " · "로 이은 것. 예전 기록은 직접 쓴 내용) */
    val note: String,
    val nearPath: String,          // 원본 사진
    val farPath: String?,          // 원본 사진
    val tags: List<String> = emptyList(),   // 선택한 작업 항목 키워드
    val customTag: String = "",             // 기타(직접 입력)
    val detail: String = "",                // 상세 메모 (여러 줄)
    val nearArrows: List<Arrow> = emptyList(),
    val farArrows: List<Arrow> = emptyList(),
    val nearMeasures: List<Measure> = emptyList(),
    val farMeasures: List<Measure> = emptyList(),
    val nearMarked: String? = null,  // 화살표를 그린 사진 (없으면 원본 사용)
    val farMarked: String? = null,
    val extraPaths: List<String> = emptyList(),   // 원경·근경 외 추가 사진
) {
    val hasLocation get() = lat != null && lng != null
    val day: String get() = DAY.format(Date(time))
    val timeText: String get() = TIME.format(Date(time))
    val dateTimeText: String get() = DATETIME.format(Date(time))
    val nearShown: String get() = nearMarked ?: nearPath
    val farShown: String? get() = farMarked ?: farPath

    fun toJson() = JSONObject().apply {
        put("id", id); put("time", time)
        put("lat", lat ?: JSONObject.NULL); put("lng", lng ?: JSONObject.NULL)
        put("accuracy", accuracy?.toDouble() ?: JSONObject.NULL)
        put("address", address); put("note", note)
        put("nearPath", nearPath); put("farPath", farPath ?: JSONObject.NULL)
        put("tags", JSONArray(tags)); put("customTag", customTag); put("detail", detail)
        put("nearArrows", Arrow.listToJson(nearArrows)); put("farArrows", Arrow.listToJson(farArrows))
        put("nearMeasures", Measure.listToJson(nearMeasures)); put("farMeasures", Measure.listToJson(farMeasures))
        put("nearMarked", nearMarked ?: JSONObject.NULL); put("farMarked", farMarked ?: JSONObject.NULL)
        put("extraPaths", JSONArray(extraPaths))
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
            tags = o.optJSONArray("tags")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
            customTag = o.optString("customTag"),
            detail = o.optString("detail"),
            nearArrows = Arrow.listFromJson(o.optJSONArray("nearArrows")),
            farArrows = Arrow.listFromJson(o.optJSONArray("farArrows")),
            nearMeasures = Measure.listFromJson(o.optJSONArray("nearMeasures")),
            farMeasures = Measure.listFromJson(o.optJSONArray("farMeasures")),
            nearMarked = if (o.isNull("nearMarked") || !o.has("nearMarked")) null else o.getString("nearMarked"),
            farMarked = if (o.isNull("farMarked") || !o.has("farMarked")) null else o.getString("farMarked"),
            extraPaths = o.optJSONArray("extraPaths")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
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
        (listOfNotNull(r.nearPath, r.farPath, r.nearMarked, r.farMarked) + r.extraPaths).forEach { File(it).delete() }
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
