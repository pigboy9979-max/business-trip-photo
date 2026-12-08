package com.tripphoto.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AColor
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** 회사 작업지시서(한글 .hwpx) 만들기·저장·공유 */
object WorkOrder {
    private const val PREFS = "work_order"
    const val MIME = "application/hwp+zip"

    data class Settings(val title: String, val contractor: String, val issuer: String, val manager: String)

    fun loadSettings(context: Context): Settings {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return Settings(
            title = p.getString("title", null) ?: "2026년 하반기 도로시설물 정비 연간단가 공사(운정교하동)",
            contractor = p.getString("contractor", null) ?: "호연건설",
            issuer = p.getString("issuer", null) ?: "파주시 도로관리과",
            manager = p.getString("manager", null) ?: "",
        )
    }

    /** 설정 화면에서 기본 정보만 저장 */
    fun saveBasic(context: Context, s: Settings) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("title", s.title).putString("contractor", s.contractor)
            .putString("issuer", s.issuer).putString("manager", s.manager).apply()
    }

    fun saveSettings(context: Context, s: Settings, number: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("title", s.title).putString("contractor", s.contractor)
            .putString("issuer", s.issuer).putString("manager", s.manager)
            .putString("lastNo", number).apply()
    }

    /** 지난번 지시번호 (처음이면 빈칸) */
    fun lastNumber(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("lastNo", null) ?: ""

    /** 지난번 지시번호 + 1 (처음이면 빈칸) */
    fun nextNumber(context: Context): String {
        val last = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("lastNo", null)
        return last?.toIntOrNull()?.let { "${it + 1}" } ?: ""
    }

    suspend fun create(context: Context, records: List<Record>, header: HwpxBuilder.Header): File =
        withContext(Dispatchers.IO) {
            val items = records.map { r ->
                HwpxBuilder.Item(
                    loc = HwpxBuilder.jibun(r.address).ifBlank { "위치 미상" },
                    work = r.note,
                    length = HwpxBuilder.lengthFrom((r.nearMeasures + r.farMeasures).map { it.label }),
                    memo = r.detail.ifBlank { r.note },
                    map = if (r.hasLocation) Report.staticMap(listOf(r), 1600, 1600 * HwpxBuilder.MAP_H / HwpxBuilder.MAP_W)
                        ?.let { boxJpg(it, HwpxBuilder.MAP_W, HwpxBuilder.MAP_H, crop = true) } else null,
                    photos = r.slots.mapNotNull { (label, path) -> path?.let { photoJpg(it, label) } } +
                        r.extraPaths.mapNotNull { photoJpg(it, null) },
                )
            }
            val dir = File(context.cacheDir, "reports").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val f = File(dir, fileName(header))
            context.assets.open("work_order_template.hwpx").use { tin ->
                f.outputStream().use { HwpxBuilder.build(tin, it, header, items) }
            }
            f
        }

    private fun photoJpg(path: String, label: String?): ByteArray? {
        val bmp = loadBitmap(path, 1600) ?: return null
        return boxJpg(bmp, HwpxBuilder.PHOTO_W, HwpxBuilder.PHOTO_H, crop = false, label = label).also { bmp.recycle() }
    }

    /** 칸 비율에 맞춘 그림으로 만들어 JPG 로 (crop=false 면 흰 여백을 두고 전체가 보이게) */
    private fun boxJpg(src: Bitmap, boxW: Int, boxH: Int, crop: Boolean, label: String? = null): ByteArray {
        val outW = 1400
        val outH = (outW.toLong() * boxH / boxW).toInt()
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(AColor.WHITE)
        val scale = if (crop) maxOf(outW.toFloat() / src.width, outH.toFloat() / src.height)
        else minOf(outW.toFloat() / src.width, outH.toFloat() / src.height)
        val w = src.width * scale; val h = src.height * scale
        c.drawBitmap(src, null, RectF((outW - w) / 2, (outH - h) / 2, (outW + w) / 2, (outH + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        // 사진 제목(예: 근경·원경, 전·후)을 왼쪽 위에 표시
        if (!label.isNullOrBlank()) {
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AColor.WHITE; textSize = 56f; typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AColor.argb(200, 0x22, 0x39, 0x5A) }
            val left = (outW - w) / 2 + 16f; val top = (outH - h) / 2 + 16f
            val tw = tp.measureText(label)
            c.drawRoundRect(RectF(left, top, left + tw + 40f, top + 80f), 14f, 14f, bg)
            c.drawText(label, left + 20f, top + 58f, tp)
        }
        val bos = ByteArrayOutputStream()
        out.compress(Bitmap.CompressFormat.JPEG, 85, bos)
        out.recycle()
        return bos.toByteArray()
    }

    /** '다운로드/출장사진/작업지시서' 폴더에도 저장 (밴드 글쓰기에서 직접 첨부할 때 찾기 쉽게) */
    fun saveToDownloads(context: Context, file: File): Boolean =
        PhotoFiles.saveToFolder(context, file, PhotoFiles.SUB_WORK_ORDER, MIME)

    const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    /**
     * 작업대장용 엑셀: 지시서 1건 = 파일 1개, 칸 모양 항상 같음 (회사 PC 엑셀 '폴더에서' 로 합치기).
     * 사진은 알아볼 수 있는 작은 크기(긴 쪽 320픽셀)로 2장까지 넣음.
     */
    suspend fun createXlsx(context: Context, records: List<Record>, header: HwpxBuilder.Header): File =
        withContext(Dispatchers.IO) {
            val no = if (header.number.isBlank()) "" else "제${header.number}호"
            val rows = records.mapIndexed { i, r ->
                XlsxBuilder.Row(
                    date = header.date, number = no, title = header.title, contractor = header.contractor,
                    seq = i + 1,
                    jibun = HwpxBuilder.jibun(r.address).ifBlank { "위치 미상" },
                    address = r.address,
                    work = r.note,
                    memo = r.detail,
                    length = HwpxBuilder.lengthFrom((r.nearMeasures + r.farMeasures).map { it.label }),
                    photos = r.slots.mapNotNull { it.second }.take(2).mapNotNull { thumb(it) },
                    photoNames = r.slots.mapNotNull { (label, path) -> path?.let { "$label: ${File(it).name}" } }
                        .plus(r.extraPaths.map { "추가: ${File(it).name}" }).joinToString(", "),
                )
            }
            val dir = File(context.cacheDir, "reports").apply { mkdirs() }
            val f = File(dir, xlsxName(header))
            f.outputStream().use { XlsxBuilder.build(it, rows) }
            f
        }

    /** 작은 사진 (긴 쪽 320픽셀, 장당 약 20KB) */
    private fun thumb(path: String): XlsxBuilder.Photo? {
        val src = loadBitmap(path, 640) ?: return null
        val s = 320f / maxOf(src.width, src.height)
        val bmp = if (s < 1f) Bitmap.createScaledBitmap(src, (src.width * s).toInt().coerceAtLeast(1),
            (src.height * s).toInt().coerceAtLeast(1), true) else src
        val bos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 70, bos)
        val p = XlsxBuilder.Photo(bos.toByteArray(), bmp.width, bmp.height)
        if (bmp !== src) bmp.recycle()
        src.recycle()
        return p
    }

    /** 엑셀 파일 이름: 작업기록_날짜_제N호_시공사.xlsx */
    fun xlsxName(h: HwpxBuilder.Header): String {
        fun clean(s: String) = s.replace(Regex("""[\\/:*?"<>|\n\r\t]"""), " ").replace(Regex("\\s+"), " ").trim()
        val parts = listOf(
            "작업기록", h.date, if (h.number.isBlank()) "" else "제${h.number}호", clean(h.contractor),
        ).filter { it.isNotBlank() }
        return parts.joinToString("_").take(150) + ".xlsx"
    }

    fun shareXlsx(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = XLSX_MIME
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "작업대장 엑셀 보내기"))
    }

    /** 파일 이름: 공사명_작업지시서_제N호_날짜_시공사.hwpx (파일 이름에 못 쓰는 글자는 뺌) */
    fun fileName(h: HwpxBuilder.Header): String {
        fun clean(s: String) = s.replace(Regex("""[\\/:*?"<>|\n\r\t]"""), " ").replace(Regex("\\s+"), " ").trim()
        val parts = listOf(
            clean(h.title), "작업지시서",
            if (h.number.isBlank()) "" else "제${h.number}호",
            h.date.replace("-", ""), clean(h.contractor),
        ).filter { it.isNotBlank() }
        return parts.joinToString("_").take(150) + ".hwpx"
    }

    /** 밴드 게시물에 함께 붙는 글 */
    fun postText(h: HwpxBuilder.Header, records: List<Record>): String = buildString {
        append("[${h.title}] 작업지시서")
        if (h.number.isNotBlank()) append(" 제${h.number}호")
        append("\n")
        append("지시일자: ${h.date}\n")
        if (h.period.isNotBlank()) append("작업기간: ${h.period}\n")
        if (h.contractor.isNotBlank()) append("계약상대자: ${h.contractor}\n")
        append("작업지시 내역 (${records.size}건)\n")
        records.forEachIndexed { i, r ->
            append("${i + 1}. ${HwpxBuilder.jibun(r.address).ifBlank { "위치 미상" }} - ${r.note.ifBlank { "(내용 없음)" }}\n")
        }
        append("※ 첨부 한글 파일(위치도 및 현장사진 포함)을 확인해 주세요.")
    }

    fun share(context: Context, file: File, title: String = file.nameWithoutExtension, text: String? = null) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = MIME
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            text?.let { putExtra(Intent.EXTRA_TEXT, it) }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "작업지시서 보내기 (밴드 선택)"))
    }
}

/** 공유 버튼: 누르면 '이미지(JPG)' / '작업지시서(한글)' 중 고름 */
@Composable
fun ShareMenuButton(records: List<Record>, withLabel: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var making by remember { mutableStateOf(false) }
    var workOrder by remember { mutableStateOf(false) }
    var excel by remember { mutableStateOf(false) }
    val enabled = records.isNotEmpty() && !making

    Box {
        if (withLabel) {
            TextButton({ menu = true }, enabled = enabled) {
                if (making) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.Share, null)
                Spacer(Modifier.width(4.dp))
                Text(if (making) "만드는 중…" else "공유")
            }
        } else {
            IconButton({ menu = true }, enabled = enabled) {
                if (making) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.Share, "공유")
            }
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(
                text = { Text("작업지시서(한글)로 공유") },
                onClick = { menu = false; workOrder = true },
            )
            DropdownMenuItem(
                text = { Text("작업대장(엑셀)로 공유") },
                onClick = { menu = false; excel = true },
            )
            DropdownMenuItem(
                text = { Text("이미지(JPG)로 공유") },
                onClick = {
                    menu = false
                    making = true
                    scope.launch {
                        try {
                            val files = Report.create(context, records)
                            if (Report.saveToGallery(context, files))
                                    Toast.makeText(context, "'${PhotoFiles.folderText(PhotoFiles.SUB_REPORT)}' 폴더에 ${files.size}장 저장됨", Toast.LENGTH_SHORT).show()
                            Report.share(context, files)
                        } catch (e: Exception) {
                            Toast.makeText(context, "이미지 생성 실패: ${e.message}", Toast.LENGTH_LONG).show()
                        } finally {
                            making = false
                        }
                    }
                },
            )
        }
    }

    if (excel) {
        WorkOrderDialog(
            records = records,
            forExcel = true,
            onDismiss = { excel = false },
            onMake = { header, chosen ->
                excel = false
                making = true
                scope.launch {
                    try {
                        val f = WorkOrder.createXlsx(context, chosen, header)
                        if (PhotoFiles.saveToFolder(context, f, PhotoFiles.SUB_LEDGER, WorkOrder.XLSX_MIME))
                            Toast.makeText(context, "'${PhotoFiles.folderText(PhotoFiles.SUB_LEDGER)}' 폴더에도 저장됨", Toast.LENGTH_SHORT).show()
                        WorkOrder.shareXlsx(context, f)
                    } catch (e: Exception) {
                        Toast.makeText(context, "엑셀 만들기 실패: ${e.message}", Toast.LENGTH_LONG).show()
                    } finally {
                        making = false
                    }
                }
            },
        )
    }

    if (workOrder) {
        WorkOrderDialog(
            records = records,
            onDismiss = { workOrder = false },
            onMake = { header, chosen ->
                workOrder = false
                making = true
                scope.launch {
                    try {
                        val f = WorkOrder.create(context, chosen, header)
                        val saved = WorkOrder.saveToDownloads(context, f)
                        // 작업대장 엑셀도 함께 만들어 '작업대장' 폴더에 남김 (실패해도 지시서 공유는 계속)
                        val xlsxSaved = try {
                            PhotoFiles.saveToFolder(context, WorkOrder.createXlsx(context, chosen, header),
                                PhotoFiles.SUB_LEDGER, WorkOrder.XLSX_MIME)
                        } catch (e: Exception) { false }
                        if (saved) Toast.makeText(
                            context,
                            "'${PhotoFiles.folderText(PhotoFiles.SUB_WORK_ORDER)}' 폴더에 저장됨" +
                                if (xlsxSaved) "\n작업대장 엑셀은 '${PhotoFiles.folderText(PhotoFiles.SUB_LEDGER)}'" else "",
                            Toast.LENGTH_LONG,
                        ).show()
                        WorkOrder.share(context, f, "${header.title} 작업지시서", WorkOrder.postText(header, chosen))
                    } catch (e: Exception) {
                        Toast.makeText(context, "작업지시서 만들기 실패: ${e.message}", Toast.LENGTH_LONG).show()
                    } finally {
                        making = false
                    }
                }
            },
        )
    }
}

/** 공유할 때 입력: 지시번호·작업기간 (+ 처음 한 번: 공사명·계약상대자·지시자·담당자) */
@Composable
fun WorkOrderDialog(
    records: List<Record>,
    onDismiss: () -> Unit,
    onMake: (HwpxBuilder.Header, List<Record>) -> Unit,
    forExcel: Boolean = false,      // 엑셀만 따로 보낼 때: 지시번호는 지난번 번호 그대로
) {
    val context = LocalContext.current
    val saved = remember { WorkOrder.loadSettings(context) }
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.KOREA).format(java.util.Date()) }
    val until = remember {
        SimpleDateFormat("yyyy-MM-dd", Locale.KOREA).format(Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, 14) }.time)
    }
    var number by remember { mutableStateOf(if (forExcel) WorkOrder.lastNumber(context) else WorkOrder.nextNumber(context)) }
    var period by remember { mutableStateOf("$today ~ $until") }
    var title by remember { mutableStateOf(saved.title) }
    var contractor by remember { mutableStateOf(saved.contractor) }
    var issuer by remember { mutableStateOf(saved.issuer) }
    var manager by remember { mutableStateOf(saved.manager) }
    var showBasic by remember { mutableStateOf(saved.manager.isBlank()) }
    // 시공사별로 나눠 지시할 수 있게: 이번 지시서에 넣을 기록만 고름 (처음엔 모두 선택)
    val chosenIds = remember { mutableStateListOf<String>().apply { addAll(records.map { it.id }) } }
    val chosen = records.filter { it.id in chosenIds }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text((if (forExcel) "작업대장 엑셀 만들기" else "작업지시서 만들기") + " (${chosen.size}건)") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("작업지시-제", fontSize = 15.sp)
                    OutlinedTextField(
                        number, { v -> number = v.filter { it.isDigit() }.take(5) },
                        Modifier.width(110.dp).padding(horizontal = 6.dp), singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    Text("호", fontSize = 15.sp)
                }
                OutlinedTextField(period, { period = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("작업기간") })
                OutlinedTextField(
                    contractor, { contractor = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("계약상대자 (시공사)") },
                )
                if (records.size > 1) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("넣을 기록 고르기", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = AppColors.Navy,
                            modifier = Modifier.weight(1f))
                        Text(
                            if (chosen.size == records.size) "모두 해제" else "모두 선택",
                            fontSize = 13.sp, color = AppColors.Accent,
                            modifier = Modifier.clickable {
                                if (chosen.size == records.size) chosenIds.clear()
                                else { chosenIds.clear(); chosenIds.addAll(records.map { it.id }) }
                            }.padding(4.dp),
                        )
                    }
                    records.forEachIndexed { i, r ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                if (r.id in chosenIds) chosenIds.remove(r.id) else chosenIds.add(r.id)
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(r.id in chosenIds, { on -> if (on) chosenIds.add(r.id) else chosenIds.remove(r.id) })
                            PhotoImage(r.nearShown, Modifier.size(40.dp).frame(), maxDim = 160)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text("${i + 1}. " + r.note.ifBlank { "(내용 없음)" }, fontSize = 13.sp, maxLines = 1)
                                Text(HwpxBuilder.jibun(r.address).ifBlank { "위치 미상" }, fontSize = 12.sp,
                                    color = AppColors.SubText, maxLines = 1)
                            }
                        }
                    }
                }
                Text("지시일자: $today (오늘)", fontSize = 13.sp, color = AppColors.SubText)
                Text(
                    if (showBasic) "▲ 기본 정보 (한 번 저장하면 다음부터 자동)" else "▼ 기본 정보 바꾸기",
                    color = AppColors.Navy, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                    modifier = Modifier.clickable { showBasic = !showBasic },
                )
                if (showBasic) {
                    OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("공사명") })
                    OutlinedTextField(issuer, { issuer = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("지시자") })
                    OutlinedTextField(
                        manager, { manager = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("담당자 (예: 시설 6급 홍길동)") },
                    )
                }
                Text(
                    if (forExcel) "지시서와 같은 지시번호로 만들면 대장에서 함께 찾기 쉬워요."
                    else "만든 파일은 공유 창에서 '밴드'를 고르면 글에 첨부됩니다. 작업대장 엑셀도 함께 저장됩니다.",
                    fontSize = 12.sp, color = Color.Gray,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = chosen.isNotEmpty(), onClick = {
                val s = WorkOrder.Settings(title.trim(), contractor.trim(), issuer.trim(), manager.trim())
                WorkOrder.saveSettings(context, s, number)
                onMake(HwpxBuilder.Header(s.title, number, today, period.trim(), s.contractor, s.issuer, s.manager), chosen)
            }) { Text(if (forExcel) "엑셀 만들어서 공유" else "만들어서 공유") }
        },
        dismissButton = { TextButton(onDismiss) { Text("취소") } },
    )
}
