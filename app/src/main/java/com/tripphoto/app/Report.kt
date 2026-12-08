package com.tripphoto.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 보고서 이미지(JPG, A4 비율). 카톡에서 사진처럼 바로 보이고 인쇄해도 선명하게 고해상도로 만듦.
 * - 여러 지점이면 첫 장: 그날 전체 동선 지도 + 목록
 * - 지점마다 한 장: 제목·주소·메모, 근경/원경 사진, 위치도
 */
object Report {
    private const val W = 595 // A4 (pt 기준 좌표)
    private const val H = 842
    private const val M = 36f
    /** 출력 배율: 595x842 → 1785x2526 픽셀 (A4 약 216dpi) */
    private const val SCALE = 3f

    suspend fun create(context: Context, records: List<Record>): List<File> = withContext(Dispatchers.IO) {
        val day = records.firstOrNull()?.day ?: ""
        val total = records.sumOf { 1 + (it.extraPaths.size + 3) / 4 } + if (records.size > 1) 1 else 0
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }   // 지난번 만든 이미지 정리
        val stamp = SimpleDateFormat("HHmmss", Locale.KOREA).format(Date())
        val files = mutableListOf<File>()
        var pageNo = 1

        fun page(name: String, draw: (Canvas) -> Unit) {
            val bmp = Bitmap.createBitmap((W * SCALE).toInt(), (H * SCALE).toInt(), Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawColor(Color.WHITE)
            c.scale(SCALE, SCALE)
            draw(c)
            val f = File(dir, name)
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            bmp.recycle()
            files += f
        }

        if (records.size > 1) {
            val n = pageNo
            page("출장보고_${day}_${stamp}_%02d.jpg".format(n)) { drawSummary(it, records, day, n, total) }
            pageNo++
        }
        records.forEachIndexed { i, r ->
            val n = pageNo
            val name = if (records.size == 1) "출장사진_${day}_${r.timeText.replace(":", "")}.jpg"
            else "출장보고_${day}_${stamp}_%02d.jpg".format(n)
            page(name) { drawRecord(it, r, if (records.size > 1) i + 1 else null, n, total) }
            pageNo++
            // 추가 사진: 한 장에 4장씩
            r.extraPaths.chunked(4).forEachIndexed { k, four ->
                val m = pageNo
                page("출장보고_${day}_${stamp}_%02d.jpg".format(m)) { drawExtras(it, r, if (records.size > 1) i + 1 else null, four, m, total) }
                pageNo++
            }
        }
        files
    }

    /** 갤러리 '출장사진' 폴더에도 저장 */
    fun saveToGallery(context: Context, files: List<File>): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return try {
            files.forEach { file ->
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/출장사진")
                }
                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return false
                context.contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    /** 카카오톡·메일·Quick Share 등으로 여러 장을 한 번에 보내기 */
    fun share(context: Context, files: List<File>) {
        val uris = ArrayList(files.map { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it) })
        val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uris[0])
        } else Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/jpeg"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(intent, "보고서 보내기"))
    }
    // ---------- 그리기 ----------

    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 18f; typeface = Typeface.DEFAULT_BOLD; color = Color.rgb(0x22, 0x39, 0x5A)
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0xC8, 0x55, 0x3D) }
    private val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11f; typeface = Typeface.DEFAULT_BOLD; color = Color.DKGRAY
    }
    private val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; color = Color.BLACK }
    private val smallBodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10.5f; color = Color.rgb(0x6B, 0x76, 0x84) }
    private val smallPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8f; color = Color.GRAY }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(200, 200, 200); style = Paint.Style.STROKE; strokeWidth = 0.8f }
    private val fillPaint = Paint().apply { color = Color.rgb(240, 240, 240) }
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    private fun footer(c: Canvas, pageNo: Int, total: Int) {
        c.drawText("$pageNo / $total", W / 2f - 10, H - 20f, smallPaint)
    }

    private fun drawRecord(c: Canvas, r: Record, number: Int?, pageNo: Int, total: Int) {
        var y = M + 6
        // 상단 제목: 내용(제목) + 위치(도로명·지번 주소)
        val title = (number?.let { "$it. " } ?: "") + r.note.ifBlank { "(내용 없음)" }
        y += text(c, title, M, y, W - 2 * M, titlePaint, maxLines = 2) + 4
        c.drawCircle(M + 3f, y + 7.5f, 2.6f, accentPaint)
        y += text(c, r.address.ifBlank { "위치 미상" }, M + 10, y, W - 2 * M - 10, smallBodyPaint, maxLines = 3) + 8
        // 상세 메모
        if (r.detail.isNotBlank()) {
            y += text(c, r.detail, M, y, W - 2 * M, bodyPaint, maxLines = 6) + 8
        }
        y += 4

        // 근경 / 원경 (화살표 표시한 사진이 있으면 그것을 사용)
        val gap = 10f
        val slots = r.slots
        val n = slots.size
        val photoW = (W - 2 * M - gap * (n - 1)) / n
        val photoH = (if (r.detail.isNotBlank()) 255f else 290f) * (if (n >= 3) 0.8f else 1f)
        slots.forEachIndexed { k, (label, path) ->
            val x = M + k * (photoW + gap)
            photo(c, path, RectF(x, y, x + photoW, y + photoH), label)
        }
        y += photoH + 14

        // 위치도
        val mapH = maxOf(160f, minOf(320f, H - 40f - y))
        val mapRect = RectF(M, y, W - M, y + mapH)
        val map = if (r.hasLocation) staticMap(listOf(r), 1600, (1600 * mapH / (W - 2 * M)).toInt()) else null
        c.save(); c.clipPath(rounded(mapRect))
        if (map != null) drawFit(c, map, mapRect, crop = true)
        else placeholder(c, mapRect, if (r.hasLocation) "위치도 (네이버 지도 키 설정 후 표시)\n${coordText(r.lat, r.lng)}" else "위치 정보 없음")
        c.restore()
        c.drawRoundRect(mapRect, RADIUS, RADIUS, linePaint)
        c.drawText("위치도", M + 6, y + 13, labelPaint)
        footer(c, pageNo, total)
    }

    private fun drawExtras(c: Canvas, r: Record, number: Int?, paths: List<String>, pageNo: Int, total: Int) {
        var y = M + 6
        val title = (number?.let { "$it. " } ?: "") + "추가 사진 · " + r.note.ifBlank { "(내용 없음)" }
        y += text(c, title, M, y, W - 2 * M, titlePaint, maxLines = 2) + 4
        c.drawCircle(M + 3f, y + 7.5f, 2.6f, accentPaint)
        y += text(c, r.address.ifBlank { "위치 미상" }, M + 10, y, W - 2 * M - 10, smallBodyPaint, maxLines = 2) + 12
        val gap = 10f
        val cw = (W - 2 * M - gap) / 2
        val ch = (H - 40f - y - gap) / 2
        paths.forEachIndexed { k, path ->
            val x = M + (k % 2) * (cw + gap)
            val yy = y + (k / 2) * (ch + gap)
            photo(c, path, RectF(x, yy, x + cw, yy + ch), "추가")
        }
        footer(c, pageNo, total)
    }

    private fun drawSummary(c: Canvas, records: List<Record>, day: String, pageNo: Int, total: Int) {
        var y = M + 6
        y += text(c, "출장 사진 보고서", M, y, W - 2 * M, titlePaint) + 4
        c.drawText("$day · ${records.size}개 지점", M, y + 9, smallPaint)
        y += 20

        val mapH = 330f
        val rect = RectF(M, y, W - M, y + mapH)
        val map = staticMap(records.filter { it.hasLocation }, 1600, (1600 * mapH / (W - 2 * M)).toInt())
        if (map != null) drawFit(c, map, rect, crop = true) else placeholder(c, rect, "동선 지도 (네이버 지도 키 설정 후 표시)")
        c.drawRect(rect, linePaint)
        y += mapH + 18

        // 목록
        val colNo = M; val colTime = M + 26; val colAddr = M + 70; val colNote = M + 300
        c.drawText("번호", colNo, y, labelPaint); c.drawText("시각", colTime, y, labelPaint)
        c.drawText("위치", colAddr, y, labelPaint); c.drawText("내용", colNote, y, labelPaint)
        y += 6
        c.drawLine(M, y, W - M, y, linePaint)
        y += 4
        for ((i, r) in records.withIndex()) {
            if (y > H - 60) { c.drawText("… 이하 생략 (각 지점은 다음 쪽 참고)", M, y + 10, smallPaint); break }
            c.drawText("${i + 1}", colNo + 4, y + 11, bodyPaint)
            c.drawText(r.timeText, colTime, y + 11, bodyPaint)
            val h1 = text(c, r.address.ifBlank { "-" }, colAddr, y, colNote - colAddr - 8, bodyPaint, maxLines = 2)
            val h2 = text(c, r.note.ifBlank { "-" }, colNote, y, W - M - colNote, bodyPaint, maxLines = 2)
            y += maxOf(h1, h2, 14f) + 6
            c.drawLine(M, y - 3, W - M, y - 3, linePaint)
        }
        footer(c, pageNo, total)
    }

    private fun field(c: Canvas, label: String, value: String, y: Float): Float {
        c.drawText(label, M, y + 11, labelPaint)
        return text(c, value, M + 40, y, W - 2 * M - 40, bodyPaint) + 8
    }

    /** 줄바꿈 텍스트를 그리고 높이를 돌려줌 */
    private fun text(c: Canvas, s: String, x: Float, y: Float, width: Float, paint: TextPaint, maxLines: Int = 20): Float {
        val layout = StaticLayout.Builder.obtain(s, 0, s.length, paint, width.toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(maxLines)
            .setEllipsize(android.text.TextUtils.TruncateAt.END)
            .build()
        c.save(); c.translate(x, y); layout.draw(c); c.restore()
        return layout.height.toFloat()
    }

    private const val RADIUS = 6f
    private fun rounded(rect: RectF) = android.graphics.Path().apply {
        addRoundRect(rect, RADIUS, RADIUS, android.graphics.Path.Direction.CW)
    }

    private fun photo(c: Canvas, path: String?, rect: RectF, label: String) {
        val bmp = path?.let { loadBitmap(it, 1400) }
        c.save(); c.clipPath(rounded(rect))
        if (bmp != null) {
            drawFit(c, bmp, rect, crop = false)
            bmp.recycle()
        } else placeholder(c, rect, "$label 사진 없음")
        val tw = labelPaint.measureText(label)
        c.drawRect(rect.left, rect.top, rect.left + tw + 12, rect.top + 17, Paint().apply { color = Color.WHITE })
        c.drawText(label, rect.left + 6, rect.top + 13, labelPaint)
        c.restore()
        c.drawRoundRect(rect, RADIUS, RADIUS, linePaint)
    }

    private fun placeholder(c: Canvas, rect: RectF, msg: String) {
        c.drawRect(rect, fillPaint)
        val h = StaticLayout.Builder.obtain(msg, 0, msg.length, bodyPaint, (rect.width() - 20).toInt())
            .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        c.save(); c.translate(rect.left + 10, rect.centerY() - h.height / 2f); h.draw(c); c.restore()
    }

    /** crop=true: 칸을 꽉 채움(가장자리 잘림), false: 전체가 보이게 맞춤 */
    private fun drawFit(c: Canvas, bmp: Bitmap, rect: RectF, crop: Boolean) {
        val scale = if (crop) maxOf(rect.width() / bmp.width, rect.height() / bmp.height)
        else minOf(rect.width() / bmp.width, rect.height() / bmp.height)
        val w = bmp.width * scale; val h = bmp.height * scale
        val dst = RectF(rect.centerX() - w / 2, rect.centerY() - h / 2, rect.centerX() + w / 2, rect.centerY() + h / 2)
        if (!crop) c.drawRect(rect, fillPaint)
        c.save(); c.clipRect(rect); c.drawBitmap(bmp, null, dst, bmpPaint); c.restore()
    }

    /** 네이버 Static Map API로 지도 이미지 받기. 키가 없거나 실패하면 null. */
    fun staticMap(records: List<Record>, w: Int, h: Int): Bitmap? {
        val id = BuildConfig.NAVER_CLIENT_ID
        val secret = BuildConfig.NAVER_CLIENT_SECRET
        if (id.isBlank() || secret.isBlank() || records.isEmpty()) return null
        val pw = minOf(w / 2, 1024); val ph = minOf(h / 2, 1024)
        val sb = StringBuilder("https://maps.apigw.ntruss.com/map-static/v2/raster?w=$pw&h=$ph&scale=2&format=png&lang=ko")
        if (records.size == 1) {
            val r = records[0]
            sb.append("&center=${r.lng},${r.lat}&level=15")
            sb.append("&markers=").append(enc("type:d|size:mid|color:red|pos:${r.lng} ${r.lat}"))
        } else {
            records.forEachIndexed { i, r ->
                sb.append("&markers=").append(enc("type:n|size:mid|color:red|label:${i + 1}|pos:${r.lng} ${r.lat}"))
            }
        }
        return try {
            val conn = URL(sb.toString()).openConnection() as HttpURLConnection
            conn.setRequestProperty("x-ncp-apigw-api-key-id", id)
            conn.setRequestProperty("x-ncp-apigw-api-key", secret)
            conn.connectTimeout = 8000; conn.readTimeout = 8000
            if (conn.responseCode != 200) null else conn.inputStream.use { BitmapFactory.decodeStream(it) }
        } catch (e: Exception) {
            null
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
