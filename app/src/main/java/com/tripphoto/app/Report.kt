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
import android.graphics.pdf.PdfDocument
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
 * A4 PDF 보고서.
 * - 여러 지점이면 1쪽: 전체 동선 지도 + 목록
 * - 지점마다 1쪽: 근경/원경 사진, 위치도, 위치·내용·촬영시각
 */
object Report {
    private const val W = 595 // A4 (pt)
    private const val H = 842
    private const val M = 36f

    suspend fun create(context: Context, records: List<Record>): File = withContext(Dispatchers.IO) {
        val doc = PdfDocument()
        val day = records.firstOrNull()?.day ?: ""
        var pageNo = 1
        val total = records.size + if (records.size > 1) 1 else 0

        if (records.size > 1) {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create())
            drawSummary(page.canvas, records, day, pageNo, total)
            doc.finishPage(page)
            pageNo++
        }
        records.forEachIndexed { i, r ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create())
            drawRecord(page.canvas, r, if (records.size > 1) i + 1 else null, pageNo, total)
            doc.finishPage(page)
            pageNo++
        }

        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val stamp = SimpleDateFormat("HHmmss", Locale.KOREA).format(Date())
        val name = if (records.size == 1) "출장사진_${day}_${records[0].timeText.replace(":", "")}.pdf"
        else "출장보고서_${day}_$stamp.pdf"
        val file = File(dir, name)
        file.outputStream().use { doc.writeTo(it) }
        doc.close()
        file
    }

    /** 휴대폰 '다운로드/출장사진' 폴더에도 저장 (USB로 PC에 옮길 때 찾기 쉽게) */
    fun saveToDownloads(context: Context, file: File): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, file.name)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/출장사진")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
            context.contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
            true
        } catch (e: Exception) {
            false
        }
    }

    /** 카카오톡·메일·Quick Share 등으로 보내기 */
    fun share(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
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
        val photoW = (W - 2 * M - gap) / 2
        val photoH = if (r.detail.isNotBlank()) 255f else 290f
        photo(c, r.nearShown, RectF(M, y, M + photoW, y + photoH), "근경")
        photo(c, r.farShown, RectF(M + photoW + gap, y, W - M, y + photoH), "원경")
        y += photoH + 14

        // 위치도
        val mapH = maxOf(160f, minOf(320f, H - 40f - y))
        val mapRect = RectF(M, y, W - M, y + mapH)
        val map = if (r.hasLocation) staticMap(listOf(r), 1000, (1000 * mapH / (W - 2 * M)).toInt()) else null
        c.save(); c.clipPath(rounded(mapRect))
        if (map != null) drawFit(c, map, mapRect, crop = true)
        else placeholder(c, mapRect, if (r.hasLocation) "위치도 (네이버 지도 키 설정 후 표시)\n${coordText(r.lat, r.lng)}" else "위치 정보 없음")
        c.restore()
        c.drawRoundRect(mapRect, RADIUS, RADIUS, linePaint)
        c.drawText("위치도", M + 6, y + 13, labelPaint)
        footer(c, pageNo, total)
    }

    private fun drawSummary(c: Canvas, records: List<Record>, day: String, pageNo: Int, total: Int) {
        var y = M + 6
        y += text(c, "출장 사진 보고서", M, y, W - 2 * M, titlePaint) + 4
        c.drawText("$day · ${records.size}개 지점", M, y + 9, smallPaint)
        y += 20

        val mapH = 330f
        val rect = RectF(M, y, W - M, y + mapH)
        val map = staticMap(records.filter { it.hasLocation }, 1000, (1000 * mapH / (W - 2 * M)).toInt())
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
        val bmp = path?.let { loadBitmap(it, 900) }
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
    private fun staticMap(records: List<Record>, w: Int, h: Int): Bitmap? {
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
