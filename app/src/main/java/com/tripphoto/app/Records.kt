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
    val midPath: String? = null,                  // 가운데 사진 (예: 전/중/후 의 '중')
    val nearLabel: String = "근경",               // 사진 제목 (예: 근경/원경, 전/후, 전/중/후)
    val midLabel: String = "중",
    val farLabel: String = "원경",
) {
    val hasLocation get() = lat != null && lng != null
    val day: String get() = DAY.format(Date(time))
    val timeText: String get() = TIME.format(Date(time))
    val dateTimeText: String get() = DATETIME.format(Date(time))
    val nearShown: String get() = nearMarked ?: nearPath
    val farShown: String? get() = farMarked ?: farPath

    /** 화면·보고서에 보이는 순서의 사진 칸: (제목, 사진) */
    val slots: List<Pair<String, String?>>
        get() = listOf(nearLabel to nearShown) +
            (if (midPath != null) listOf(midLabel to midPath) else emptyList()) +
            listOf(farLabel to farShown)

    /** 이 기록이 쓰는 모든 사진 파일 */
    val allFiles: List<String>
        get() = listOfNotNull(nearPath, farPath, midPath, nearMarked, farMarked) + extraPaths

    /** 보이는 사진 전부 (칸 순서 + 추가 사진) */
    val shownPhotos: List<String>
        get() = slots.mapNotNull { it.second } + extraPaths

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
        put("midPath", midPath ?: JSONObject.NULL)
        put("nearLabel", nearLabel); put("midLabel", midLabel); put("farLabel", farLabel)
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
            midPath = if (!o.has("midPath") || o.isNull("midPath")) null else o.getString("midPath"),
            nearLabel = o.optString("nearLabel").ifBlank { "근경" },
            midLabel = o.optString("midLabel").ifBlank { "중" },
            farLabel = o.optString("farLabel").ifBlank { "원경" },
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
        r.allFiles.forEach { File(it).delete() }
        _records.value = _records.value.filter { it.id != id }
        save()
    }

    /** 바꾼 뒤 더 이상 쓰지 않는 예전 사진 파일 지우기 */
    fun deleteUnused(old: Record, new: Record) {
        (old.allFiles - new.allFiles.toSet()).forEach { File(it).delete() }
    }

    /**
     * 여러 건을 첫 건으로 합치기: 다른 건의 사진은 첫 건의 추가 사진으로 옮기고,
     * 제목·메모는 이어 붙임. 표시한(화살표) 사진은 표시된 그대로 옮김.
     */
    @Synchronized
    fun merge(ids: List<String>): Record? {
        val list = ids.mapNotNull { get(it) }.sortedBy { it.time }
        if (list.size < 2) return list.firstOrNull()
        val base = list.first()
        val others = list.drop(1)
        val moved = others.flatMap { it.shownPhotos }
        val merged = base.copy(
            extraPaths = base.extraPaths + moved,
            note = (listOf(base.note) + others.map { it.note }).filter { it.isNotBlank() }.distinct().joinToString(" · "),
            tags = (base.tags + others.flatMap { it.tags }).distinct(),
            detail = (listOf(base.detail) + others.map { it.detail }).filter { it.isNotBlank() }.joinToString("\n"),
        )
        others.forEach { o -> (o.allFiles - moved.toSet()).forEach { File(it).delete() } }
        _records.value = _records.value.filter { r -> others.none { it.id == r.id } }
        upsert(merged)
        return merged
    }

    /**
     * 한 건 나누기: 고른 사진들로 새 건을 만들고 원래 건에서는 뺌.
     * 원래 건의 사진 칸이 바뀌면 표시(화살표)는 사진에 그려진 그대로 남김.
     */
    @Synchronized
    fun split(id: String, picked: List<String>): Record? {
        val r = get(id) ?: return null
        val all = r.shownPhotos
        val take = all.filter { it in picked }
        val keep = all.filter { it !in picked }
        if (take.isEmpty() || keep.isEmpty()) return null
        val slotsUnchanged = take.all { it in r.extraPaths }
        val kept = if (slotsUnchanged) r.copy(extraPaths = r.extraPaths - take.toSet())
        else r.copy(
            nearPath = keep[0], midPath = null, farPath = keep.getOrNull(1),
            extraPaths = keep.drop(2), nearMarked = null, farMarked = null,
            nearArrows = emptyList(), farArrows = emptyList(), nearMeasures = emptyList(), farMeasures = emptyList(),
        )
        val created = r.copy(
            id = java.util.UUID.randomUUID().toString(), time = r.time + 1,
            nearPath = take[0], midPath = null, farPath = take.getOrNull(1), extraPaths = take.drop(2),
            nearMarked = null, farMarked = null,
            nearArrows = emptyList(), farArrows = emptyList(), nearMeasures = emptyList(), farMeasures = emptyList(),
        )
        // 표시 사진으로 바꿔 쓴 경우, 쓰지 않게 된 원본 파일 정리
        (r.allFiles - kept.allFiles.toSet() - created.allFiles.toSet()).forEach { File(it).delete() }
        upsert(kept)
        upsert(created)
        return created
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
