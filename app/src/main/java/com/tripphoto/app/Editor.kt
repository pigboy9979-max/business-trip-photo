package com.tripphoto.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.naver.maps.geometry.LatLng
import com.naver.maps.map.CameraUpdate
import com.naver.maps.map.MapView
import com.naver.maps.map.NaverMap
import com.naver.maps.map.NaverMapOptions
import com.naver.maps.map.overlay.Marker
import kotlinx.coroutines.launch
import java.io.File

/** 메모 입력 결과 */
data class MemoResult(
    val address: String,
    val tags: List<String>,
    val customTag: String,
    val detail: String,
    val nearArrows: List<Arrow>,
    val farArrows: List<Arrow>,
    val nearMeasures: List<Measure>,
    val farMeasures: List<Measure>,
    val nearMarked: String?,
    val farMarked: String?,
    val lat: Double?,
    val lng: Double?,
    val nearPath: String,
    val farPath: String?,
    val midPath: String?,
    val labels: List<String>,          // 사진 제목 2개 또는 3개
    val extraAdd: List<String>,        // 칸 수를 줄여 추가 사진으로 옮길 사진
) {
    val title: String get() = WorkItems.title(tags, customTag)

    /** 입력 결과를 기록에 반영 */
    fun applyTo(r: Record): Record = r.copy(
        address = address, note = title, tags = tags, customTag = customTag, detail = detail,
        lat = lat, lng = lng,
        accuracy = if (lat == r.lat && lng == r.lng) r.accuracy else null,
        nearArrows = nearArrows, farArrows = farArrows, nearMeasures = nearMeasures, farMeasures = farMeasures,
        nearMarked = nearMarked, farMarked = farMarked,
        nearPath = nearPath, farPath = farPath, midPath = midPath,
        nearLabel = labels.getOrElse(0) { "근경" },
        midLabel = if (labels.size >= 3) labels[1] else r.midLabel,
        farLabel = labels.last(),
        extraPaths = r.extraPaths + extraAdd,
    )
}

/** 사진 제목 묶음 (자주 쓰는 것) */
object PhotoLabels {
    val presets: List<List<String>> = listOf(listOf("근경", "원경"), listOf("전", "후"), listOf("전", "중", "후"))

    fun last(context: android.content.Context): List<String> =
        context.getSharedPreferences("labels", android.content.Context.MODE_PRIVATE).getString("last", null)
            ?.split("|")?.filter { it.isNotBlank() }?.takeIf { it.size in 2..3 } ?: presets[0]

    fun remember(context: android.content.Context, labels: List<String>) {
        context.getSharedPreferences("labels", android.content.Context.MODE_PRIVATE).edit()
            .putString("last", labels.joinToString("|")).apply()
    }
}

private val CardShape = RoundedCornerShape(12.dp)
private fun Modifier.card(): Modifier =
    this.clip(CardShape).background(AppColors.Card).border(1.dp, AppColors.CardBorder, CardShape)

/** 주소 앞 테라코타 점 */
@Composable
fun AccentDot(size: Int = 8) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(AppColors.Accent))
}

/**
 * 기록 입력/수정 화면. 순서: 상단 바 → 근경/원경 → 안내 → 주소 → 작업 항목 → 상세 메모 → 저장.
 * 한 화면에 스크롤 없이 들어가도록 상세 메모 칸이 남는 공간을 채움.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MemoEditor(
    nearPath: String,
    farPath: String?,
    initialAddress: String,
    onCancel: () -> Unit,
    onSave: (result: MemoResult, continueShooting: Boolean) -> Unit,
    showContinue: Boolean,
    initial: Record? = null,
    initialLat: Double? = initial?.lat,
    initialLng: Double? = initial?.lng,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var address by remember(initialAddress) { mutableStateOf(initialAddress) }
    var lat by remember { mutableStateOf(initialLat) }
    var lng by remember { mutableStateOf(initialLng) }
    val selected = remember { mutableStateListOf<String>().apply { initial?.tags?.let { addAll(it) } } }
    // 예전 기록(키워드 없이 제목만 있는 것)은 제목을 '기타'로 옮겨 그대로 유지
    var custom by remember {
        mutableStateOf(
            when {
                initial == null -> ""
                initial.tags.isEmpty() && initial.customTag.isBlank() -> initial.note
                else -> initial.customTag
            }
        )
    }
    var detail by remember { mutableStateOf(initial?.detail ?: "") }
    var nearArrows by remember { mutableStateOf(initial?.nearArrows ?: emptyList()) }
    var farArrows by remember { mutableStateOf(initial?.farArrows ?: emptyList()) }
    var nearMeasures by remember { mutableStateOf(initial?.nearMeasures ?: emptyList()) }
    var farMeasures by remember { mutableStateOf(initial?.farMeasures ?: emptyList()) }
    var nearMarked by remember { mutableStateOf(initial?.nearMarked) }
    var farMarked by remember { mutableStateOf(initial?.farMarked) }
    val createdFiles = remember { mutableListOf<File>() }
    // 사진 칸: 바꾸기(다시 찍기·갤러리) 가능
    var nearP by remember { mutableStateOf(nearPath) }
    var farP by remember { mutableStateOf(farPath) }
    var midP by remember { mutableStateOf(initial?.midPath) }
    var labels by remember {
        mutableStateOf(
            initial?.let { r -> if (r.midPath != null) listOf(r.nearLabel, r.midLabel, r.farLabel) else listOf(r.nearLabel, r.farLabel) }
                ?: PhotoLabels.last(context)
        )
    }
    var replacing by remember { mutableStateOf<String?>(null) }    // 바꿀 칸: near / mid / far
    var replaceMenu by remember { mutableStateOf<String?>(null) }
    var customLabels by remember { mutableStateOf(false) }
    var pendingShot by remember { mutableStateOf<File?>(null) }
    val photoDir = remember { File(context.filesDir, "photos").apply { mkdirs() } }

    fun setSlot(which: String, f: File) {
        createdFiles += f
        when (which) {
            "near" -> { nearP = f.path; nearArrows = emptyList(); nearMeasures = emptyList(); nearMarked = null }
            "far" -> { farP = f.path; farArrows = emptyList(); farMeasures = emptyList(); farMarked = null }
            else -> midP = f.path
        }
    }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pendingShot; val which = replacing
        pendingShot = null; replacing = null
        if (f == null || which == null) return@rememberLauncherForActivityResult
        if (!ok || f.length() == 0L) { f.delete(); return@rememberLauncherForActivityResult }
        scope.launch {
            withContext(Dispatchers.IO) { PhotoFiles.shrink(f); PhotoFiles.saveOriginal(context, f) }
            setSlot(which, f)
        }
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val which = replacing
        replacing = null
        if (uri == null || which == null) return@rememberLauncherForActivityResult
        scope.launch {
            val f = withContext(Dispatchers.IO) {
                try {
                    val out = File(photoDir, "${which}_${System.currentTimeMillis()}.jpg")
                    context.contentResolver.openInputStream(uri)?.use { i -> out.outputStream().use { i.copyTo(it) } }
                    if (out.length() > 0) { PhotoFiles.shrink(out); out } else { out.delete(); null }
                } catch (e: Exception) { null }
            }
            if (f != null) setSlot(which, f)
        }
    }
    var editing by remember { mutableStateOf<String?>(null) }
    var rendering by remember { mutableStateOf(false) }
    var pickingLocation by remember { mutableStateOf(false) }
    var focus by remember { mutableStateOf("") }   // 지금 입력 중인 칸

    fun result(): MemoResult {
        val three = labels.size >= 3
        PhotoLabels.remember(context, labels)
        return MemoResult(
            address.trim(), WorkItems.all.filter { it in selected }, custom.trim(), detail.trim(),
            nearArrows, farArrows, nearMeasures, farMeasures, nearMarked, farMarked, lat, lng,
            nearPath = nearP, farPath = farP, midPath = if (three) midP else null,
            labels = labels.map { it.trim().ifBlank { "사진" } },
            // 3칸 → 2칸으로 줄이면 가운데 사진은 추가 사진으로 옮김 (예전에 있던 것만)
            extraAdd = if (!three && midP != null && midP == initial?.midPath) listOfNotNull(midP) else emptyList(),
        )
    }
    fun cancel() { createdFiles.forEach { it.delete() }; onCancel() }

    if (pickingLocation) {
        LocationPicker(
            initial = if (lat != null && lng != null) LatLng(lat!!, lng!!) else null,
            onCancel = { pickingLocation = false },
            onDone = { p ->
                pickingLocation = false
                lat = p.latitude; lng = p.longitude
                scope.launch { address = reverseGeocode(context, p.latitude, p.longitude) }
            },
        )
        return
    }

    val which = editing
    if (which != null) {
        val src = if (which == "near") nearP else farP ?: return
        ArrowEditor(
            path = src,
            initial = if (which == "near") nearArrows else farArrows,
            initialMeasures = if (which == "near") nearMeasures else farMeasures,
            onCancel = { editing = null },
            onDone = { arrows, measures ->
                editing = null
                rendering = true
                scope.launch {
                    val out = if (arrows.isEmpty() && measures.isEmpty()) null else renderMarked(
                        src, arrows, measures, File(File(src).parentFile, "mark_${which}_${System.currentTimeMillis()}.jpg")
                    )
                    out?.let { createdFiles += it }
                    val old = if (which == "near") nearMarked else farMarked
                    old?.let { o -> createdFiles.find { it.path == o }?.let { it.delete(); createdFiles.remove(it) } }
                    if (which == "near") { nearArrows = arrows; nearMeasures = measures; nearMarked = out?.path }
                    else { farArrows = arrows; farMeasures = measures; farMarked = out?.path }
                    rendering = false
                }
            },
        )
        return
    }

    // 자판이 올라오면: 상세 메모 입력 중엔 메모 칸만, 기타 입력 중엔 사진·주소를 접어 입력칸이 자판 바로 위에 보이게
    val imeOn = WindowInsets.isImeVisible
    val onlyDetail = imeOn && focus == "detail"
    val hideTop = imeOn && (focus == "detail" || focus == "custom")
    replaceMenu?.let { which ->
        AlertDialog(
            onDismissRequest = { replaceMenu = null },
            title = { Text("사진 바꾸기") },
            text = { Text("새로 찍거나 갤러리에서 고른 사진으로 바꿔요.") },
            confirmButton = {
                TextButton({
                    replaceMenu = null
                    replacing = which
                    val f = File(photoDir, "${which}_${System.currentTimeMillis()}.jpg")
                    pendingShot = f
                    takePhoto.launch(FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f))
                }) { Text("촬영") }
            },
            dismissButton = {
                Row {
                    TextButton({ replaceMenu = null }) { Text("취소") }
                    TextButton({
                        replaceMenu = null
                        replacing = which
                        pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) { Text("갤러리") }
                }
            },
        )
    }
    if (customLabels) {
        var three by remember { mutableStateOf(labels.size >= 3) }
        var a by remember { mutableStateOf(labels[0]) }
        var b by remember { mutableStateOf(if (labels.size >= 3) labels[1] else "중") }
        var c by remember { mutableStateOf(labels.last()) }
        AlertDialog(
            onDismissRequest = { customLabels = false },
            title = { Text("사진 제목 직접 정하기") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LabelChip("2칸", !three) { three = false }
                        LabelChip("3칸", three) { three = true }
                    }
                    OutlinedTextField(a, { a = it }, singleLine = true, label = { Text("첫째 사진") })
                    if (three) OutlinedTextField(b, { b = it }, singleLine = true, label = { Text("둘째 사진") })
                    OutlinedTextField(c, { c = it }, singleLine = true, label = { Text(if (three) "셋째 사진" else "둘째 사진") })
                }
            },
            confirmButton = {
                TextButton({
                    labels = if (three) listOf(a, b, c).map { it.trim() } else listOf(a, c).map { it.trim() }
                    customLabels = false
                }) { Text("적용") }
            },
            dismissButton = { TextButton({ customLabels = false }) { Text("취소") } },
        )
    }

    Column(Modifier.fillMaxSize().background(AppColors.Background).systemBarsPadding().imePadding()) {
        // 상단 바: 흰 바탕 + 남색 글씨
        Row(
            Modifier.fillMaxWidth().background(Color.White).height(52.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton({ cancel() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "닫기", tint = AppColors.Navy) }
            Text("기록 입력", color = AppColors.Navy, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (showContinue) {
                Text(
                    "사진 버리기", color = AppColors.SubText, fontSize = 13.sp,
                    modifier = Modifier.clickable { cancel() }.padding(12.dp)
                )
            }
        }

        Column(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!hideTop) {
            // 사진 칸 (제목은 바꿀 수 있음: 근경/원경, 전/후, 전/중/후)
            Row(Modifier.fillMaxWidth().height(120.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EditorPhoto(nearMarked ?: nearP, labels[0], Modifier.weight(1f), enabled = !rendering,
                    onReplace = { replaceMenu = "near" }) { editing = "near" }
                if (labels.size >= 3) EditorPhoto(midP, labels[1], Modifier.weight(1f), enabled = !rendering,
                    onReplace = { replaceMenu = "mid" }) { replaceMenu = "mid" }
                EditorPhoto(farMarked ?: farP, labels.last(), Modifier.weight(1f), enabled = !rendering,
                    onReplace = { replaceMenu = "far" }) { if (farP != null) editing = "far" else replaceMenu = "far" }
            }
            // 사진 제목 묶음 고르기
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("사진 제목", fontSize = 12.sp, color = AppColors.SubText)
                PhotoLabels.presets.forEach { p ->
                    LabelChip(p.joinToString("/"), labels == p) { labels = p }
                }
                LabelChip("직접", labels !in PhotoLabels.presets) { customLabels = true }
            }
            // 안내 문구 (앱에만)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (rendering) CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp)
                else Icon(Icons.Outlined.Info, null, Modifier.size(13.dp), tint = Color(0xFF9AA4AF))
                Spacer(Modifier.width(4.dp))
                Text(
                    if (rendering) "화살표 그리는 중…" else "사진을 누르면 화살표 표시, '바꾸기'로 다른 사진",
                    fontSize = 11.sp, fontStyle = FontStyle.Italic, color = Color(0xFF9AA4AF),
                )
            }
            // 주소
            Row(
                Modifier.fillMaxWidth().card().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AccentDot()
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (address.isEmpty()) Text("주소 (위치 정보 없음)", fontSize = 14.sp, color = Color(0xFFAAB2BB))
                    BasicTextField(
                        address, { address = it },
                        textStyle = TextStyle(fontSize = 14.sp, color = Color(0xFF1F2933)),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) focus = "address" },
                    )
                }
                Text(
                    "지도에서 지정", color = AppColors.Navy, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.clickable { pickingLocation = true }.padding(start = 8.dp, top = 4.dp, bottom = 4.dp)
                )
            }
            }
            if (!onlyDetail) {
            // 작업 항목
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("작업 항목", color = AppColors.Navy, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                val n = selected.size + if (custom.isNotBlank()) 1 else 0
                Text("${n}개 선택", color = AppColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
            WorkItems.groups.forEach { (group, items) ->
                GroupCard(group) {
                    for (i in 0 until 3) {
                        val item = items.getOrNull(i)
                        if (item == null) Spacer(Modifier.weight(1f))
                        else ItemChip(item, item in selected, Modifier.weight(1f)) {
                            if (item in selected) selected.remove(item) else selected.add(item)
                        }
                    }
                }
            }
            GroupCard("기타") {
                Box(
                    Modifier.weight(1f).height(32.dp).clip(RoundedCornerShape(8.dp))
                        .background(AppColors.ChipBg).border(1.dp, AppColors.ChipBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (custom.isEmpty()) Text("직접 입력", fontSize = 13.sp, color = Color(0xFFAAB2BB))
                    BasicTextField(
                        custom, { custom = it }, singleLine = true,
                        textStyle = TextStyle(fontSize = 13.sp, color = Color(0xFF1F2933)),
                        modifier = Modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) focus = "custom" },
                    )
                }
            }
            }
            // 상세 메모: 남는 공간을 채우고, 긴 메모는 칸 안에서 스크롤
            Box(Modifier.weight(1f).fillMaxWidth().card().padding(12.dp)) {
                if (detail.isEmpty()) Text("상세 메모 (예: 가로 1m 포트홀, 우천 시 물고임 심함)", fontSize = 14.sp, color = Color(0xFFAAB2BB))
                BasicTextField(
                    detail, { detail = it },
                    textStyle = TextStyle(fontSize = 14.sp, color = Color(0xFF1F2933)),
                    modifier = Modifier.fillMaxSize().onFocusChanged { if (it.isFocused) focus = "detail" },
                )
            }
        }

        // 저장 버튼 (남색, 크게) — 자판이 떠 있는 동안은 숨겨 입력칸을 넓게
        if (!imeOn) Row(
            Modifier.fillMaxWidth().background(Color.White).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val navy = ButtonDefaults.buttonColors(containerColor = AppColors.Navy)
            if (showContinue) {
                OutlinedButton({ onSave(result(), false) }, Modifier.weight(1f).height(52.dp), enabled = !rendering) {
                    Text("저장하고 보기", color = AppColors.Navy, fontSize = 15.sp)
                }
                Button({ onSave(result(), true) }, Modifier.weight(1.4f).height(52.dp), enabled = !rendering, colors = navy) {
                    Text("저장하고 계속 촬영", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                Button({ onSave(result(), false) }, Modifier.weight(1f).height(52.dp), enabled = !rendering, colors = navy) {
                    Text("저장", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun EditorPhoto(
    path: String?, label: String, modifier: Modifier, enabled: Boolean,
    onReplace: () -> Unit, onClick: () -> Unit,
) {
    Box(modifier.fillMaxHeight().frame().clickable(enabled = enabled, onClick = onClick)) {
        PhotoImage(path, Modifier.fillMaxSize(), maxDim = 600)
        if (path == null) Text("+ 사진 넣기", Modifier.align(Alignment.Center), color = AppColors.Navy, fontSize = 12.sp)
        Text(
            label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(6.dp).clip(RoundedCornerShape(6.dp))
                .background(Color(0x9922395A)).padding(horizontal = 6.dp, vertical = 2.dp)
        )
        Text(
            "바꾸기", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(6.dp))
                .background(Color(0xCCC8553D)).clickable(enabled = enabled, onClick = onReplace)
                .padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun LabelChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Text(
        text, fontSize = 12.sp,
        color = if (selected) Color.White else AppColors.ChipText,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        modifier = Modifier.clip(shape).background(if (selected) AppColors.Navy else AppColors.ChipBg)
            .border(1.dp, if (selected) AppColors.Navy else AppColors.ChipBorder, shape)
            .clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

/** 묶음 카드: 왼쪽 고정 폭 묶음 이름 + 한 줄 버튼 */
@Composable
private fun GroupCard(group: String, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().card().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // 폭은 "시설물"에 맞춤. "환경안전"만 글자를 줄이고 자간을 좁혀 같은 폭에 넣음
        val long = group.length >= 4
        Text(
            group, Modifier.width(48.dp), color = AppColors.Navy, fontWeight = FontWeight.Bold,
            fontSize = if (long) 11.5.sp else 14.sp, letterSpacing = if (long) (-0.8).sp else 0.sp,
            maxLines = 1, softWrap = false,
        )
        content()
    }
}

@Composable
private fun ItemChip(item: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier.height(32.dp).clip(shape)
            .background(if (selected) AppColors.Navy else AppColors.ChipBg)
            .border(1.dp, if (selected) AppColors.Navy else AppColors.ChipBorder, shape)
            .clickable(onClick = onClick).padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            if (selected) "✓ $item" else item,
            style = TextStyle(
                color = if (selected) Color.White else AppColors.ChipText,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                textAlign = TextAlign.Center,
            ),
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 13.sp, stepSize = 0.5.sp),
        )
    }
}

/** 지도를 눌러 위치를 직접 지정 */
@Composable
fun LocationPicker(initial: LatLng?, onCancel: () -> Unit, onDone: (LatLng) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember { MapView(context, NaverMapOptions()).apply { onCreate(null) } }
    var picked by remember { mutableStateOf(initial) }
    val marker = remember { Marker() }
    var map by remember { mutableStateOf<NaverMap?>(null) }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var searchMsg by remember { mutableStateOf<String?>(null) }

    fun search() {
        if (query.isBlank() || searching) return
        focusManager.clearFocus()
        searching = true
        scope.launch {
            val center = map?.cameraPosition?.target ?: picked
            val r = geocode(context, query, center?.latitude, center?.longitude)
            searching = false
            if (r == null) {
                searchMsg = "주소를 찾지 못했어요. 다르게 입력하거나 지도를 눌러 주세요."
            } else {
                val p = LatLng(r.first, r.second)
                picked = p
                map?.moveCamera(CameraUpdate.scrollAndZoomTo(p, 17.0))
                searchMsg = null
            }
        }
    }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
            mapView.onDestroy()
        }
    }
    LaunchedEffect(Unit) {
        mapView.getMapAsync { m ->
            map = m
            initial?.let { m.moveCamera(CameraUpdate.scrollAndZoomTo(it, 15.0)) }
            m.setOnMapClickListener { _, latLng -> picked = latLng }
        }
    }
    LaunchedEffect(map, picked) {
        val m = map ?: return@LaunchedEffect
        val p = picked
        if (p == null) marker.map = null else { marker.position = p; marker.map = m }
    }

    Column(Modifier.fillMaxSize().background(AppColors.Background).systemBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().background(Color.White).height(52.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onCancel) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "닫기", tint = AppColors.Navy) }
            Text("위치 지정", color = AppColors.Navy, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        // 주소 검색: 도로명("경의로 1180")이나 지번("와동동 1415")으로 핀 이동
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                query, { query = it; searchMsg = null }, Modifier.weight(1f),
                placeholder = { Text("주소 검색 (예: 경의로 1180, 와동동 1415)", fontSize = 13.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
            )
            Spacer(Modifier.width(8.dp))
            Button(
                { search() }, Modifier.height(52.dp), enabled = !searching,
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Navy),
            ) { Text(if (searching) "찾는 중" else "검색") }
        }
        Text(
            searchMsg ?: "검색하거나 지도를 눌러 위치를 정하세요. 핀은 지도를 눌러 옮길 수 있어요.",
            fontSize = 12.sp, fontStyle = FontStyle.Italic,
            color = if (searchMsg != null) AppColors.Accent else Color(0xFF9AA4AF),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
        AndroidView({ mapView }, Modifier.weight(1f).fillMaxWidth())
        Row(Modifier.fillMaxWidth().background(Color.White).padding(12.dp)) {
            Button(
                { picked?.let(onDone) }, Modifier.fillMaxWidth().height(52.dp), enabled = picked != null,
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Navy),
            ) { Text("이 위치로", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
        }
    }
}
