package com.tripphoto.app

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 상세 화면: 같은 날 기록을 좌우로 넘겨 보기.
 * 한 건: 제목·주소·메모 / 근경·원경 / 추가 사진 / 위치도
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    allRecords: List<Record>,
    startId: String,
    repo: RecordRepository,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val startDay = remember(startId) { allRecords.find { it.id == startId }?.day }
    val list = allRecords.filter { it.day == startDay }
    if (list.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val startIndex = remember(startId) { list.indexOfFirst { it.id == startId }.coerceAtLeast(0) }
    val pager = rememberPagerState(initialPage = startIndex) { list.size }
    val current = list[pager.currentPage.coerceIn(0, list.lastIndex)]
    var editingId by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var fullPhoto by remember { mutableStateOf<String?>(null) }
    var moreMenu by remember { mutableStateOf(false) }
    var splitting by remember { mutableStateOf<String?>(null) }

    val editing = editingId?.let { id -> list.find { it.id == id } }
    if (editing != null) {
        val record = editing
        MemoEditor(
            nearPath = record.nearPath,
            farPath = record.farPath,
            initialAddress = record.address,
            showContinue = false,
            initial = record,
            onCancel = { editingId = null },
            onSave = { m, _ ->
                val latest = repo.get(record.id) ?: record
                val updated = m.applyTo(latest)
                repo.upsert(updated)
                repo.deleteUnused(latest, updated)   // 바꾼 사진·예전 표시 사진 정리
                editingId = null
            },
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("${pager.currentPage + 1} / ${list.size}", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        if (list.size > 1) Text("옆으로 넘기면 다음 건", fontSize = 11.sp, color = AppColors.SubText)
                    }
                },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로") } },
                actions = {
                    IconButton({ editingId = current.id }) { Icon(Icons.Default.Edit, "메모 수정") }
                    ShareMenuButton(listOf(current), withLabel = false)
                    IconButton({ confirmDelete = true }) { Icon(Icons.Default.Delete, "삭제") }
                    Box {
                        IconButton({ moreMenu = true }) { Icon(Icons.Default.MoreVert, "더 보기") }
                        DropdownMenu(moreMenu, { moreMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("이 건 나누기") },
                                onClick = { moreMenu = false; splitting = current.id },
                            )
                        }
                    }
                }
            )
        }
    ) { pad ->
        HorizontalPager(
            pager,
            Modifier.padding(pad).fillMaxSize(),
            key = { list[it].id },
        ) { page ->
            DetailBody(list[page], repo, onPhoto = { fullPhoto = it })
        }
    }

    if (confirmDelete) {
        val target = current
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("이 기록을 삭제할까요?") },
            text = { Text("이 건의 사진과 메모가 모두 지워지며 되돌릴 수 없습니다.") },
            confirmButton = {
                TextButton({
                    confirmDelete = false
                    val last = list.size <= 1
                    repo.delete(target.id)
                    if (last) onBack()
                }) { Text("삭제") }
            },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("취소") } }
        )
    }

    fullPhoto?.let { path -> ZoomPhotoDialog(path) { fullPhoto = null } }

    splitting?.let { id -> list.find { it.id == id } }?.let { r ->
        SplitDialog(r, onDismiss = { splitting = null }) { picked ->
            splitting = null
            val created = repo.split(r.id, picked)
            Toast.makeText(
                context, if (created != null) "새 건으로 나눴어요 (목록에서 바로 다음 건)" else "나눌 사진을 골라 주세요",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailBody(record: Record, repo: RecordRepository, onPhoto: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var removeExtra by remember { mutableStateOf<String?>(null) }
    var pendingShot by remember { mutableStateOf<File?>(null) }

    fun addExtras(paths: List<String>) {
        if (paths.isEmpty()) return
        val latest = repo.get(record.id) ?: return
        repo.upsert(latest.copy(extraPaths = latest.extraPaths + paths))
    }

    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pendingShot
        pendingShot = null
        if (f != null) {
            if (ok && f.length() > 0) {
                addExtras(listOf(f.path))
                scope.launch(Dispatchers.IO) {
                    PhotoFiles.shrink(f)                      // 1MB 이하로
                    PhotoFiles.saveOriginal(context, f)       // 갤러리에도 남김
                }
            } else f.delete()
        }
    }
    val pickPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                uris.mapIndexedNotNull { i, uri ->
                    try {
                        val f = File(repo.photoDir, "extra_${System.currentTimeMillis()}_$i.jpg")
                        context.contentResolver.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it) } }
                        if (f.length() > 0) { PhotoFiles.shrink(f); f.path } else { f.delete(); null }
                    } catch (e: Exception) {
                        null
                    }
                }
            }
            addExtras(saved)
            Toast.makeText(context, "사진 ${saved.size}장 추가됨", Toast.LENGTH_SHORT).show()
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
        // 글자 3단계: 제목(크게 굵게) / 주소(보통, 회색, 점) / 메모(보통)
        Text(
            record.note.ifBlank { "(내용 없음)" },
            fontSize = 21.sp, fontWeight = FontWeight.Bold, color = AppColors.Navy,
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            AccentDot()
            Spacer(Modifier.width(6.dp))
            Text(record.address.ifBlank { "위치 미상" }, fontSize = 14.sp, color = AppColors.SubText)
        }
        if (record.detail.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(record.detail, fontSize = 15.sp, color = Color(0xFF1F2933))
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            record.slots.forEach { (label, path) ->
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.labelMedium)
                    PhotoImage(
                        path,
                        Modifier.fillMaxWidth().aspectRatio(3f / 4f).frame().clickable { path?.let(onPhoto) }
                    )
                }
            }
        }

        // 추가 사진
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "추가 사진 ${record.extraPaths.size}장", style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton({
                val f = File(repo.photoDir, "extra_${System.currentTimeMillis()}.jpg")
                pendingShot = f
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                takePhoto.launch(uri)
            }) { Text("+ 촬영") }
            Spacer(Modifier.width(6.dp))
            OutlinedButton({
                pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }) { Text("+ 갤러리") }
        }
        if (record.extraPaths.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            record.extraPaths.chunked(3).forEach { three ->
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (k in 0 until 3) {
                        val path = three.getOrNull(k)
                        if (path == null) Spacer(Modifier.weight(1f))
                        else PhotoImage(
                            path,
                            Modifier.weight(1f).aspectRatio(1f).frame()
                                .combinedClickable(onClick = { onPhoto(path) }, onLongClick = { removeExtra = path }),
                            maxDim = 500,
                        )
                    }
                }
            }
            Text("사진을 길게 누르면 뺄 수 있어요", fontSize = 11.sp, color = Color(0xFF9AA4AF))
        }

        Spacer(Modifier.height(12.dp))
        Text("위치도", style = MaterialTheme.typography.labelMedium)
        NaverMapBox(listOf(record), Modifier.fillMaxWidth().height(260.dp).frame(), showPath = false)
    }

    removeExtra?.let { path ->
        AlertDialog(
            onDismissRequest = { removeExtra = null },
            title = { Text("이 추가 사진을 뺄까요?") },
            confirmButton = {
                TextButton({
                    removeExtra = null
                    repo.get(record.id)?.let { repo.upsert(it.copy(extraPaths = it.extraPaths - path)) }
                    File(path).delete()
                }) { Text("빼기") }
            },
            dismissButton = { TextButton({ removeExtra = null }) { Text("취소") } },
        )
    }
}

/** 나누기: 새 건으로 옮길 사진 고르기 (남는 사진이 하나는 있어야 함) */
@Composable
private fun SplitDialog(record: Record, onDismiss: () -> Unit, onSplit: (List<String>) -> Unit) {
    val photos = record.shownPhotos
    val picked = remember { mutableStateListOf<String>() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("이 건 나누기") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("새 건으로 옮길 사진을 고르세요. 위치·제목·메모는 그대로 복사돼요.", fontSize = 13.sp, color = AppColors.SubText)
                photos.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (k in 0 until 3) {
                            val p = row.getOrNull(k)
                            if (p == null) Spacer(Modifier.weight(1f))
                            else Box(
                                Modifier.weight(1f).aspectRatio(1f).frame()
                                    .clickable { if (p in picked) picked.remove(p) else picked.add(p) }
                            ) {
                                PhotoImage(p, Modifier.fillMaxSize(), maxDim = 300)
                                if (p in picked) Box(
                                    Modifier.fillMaxSize().background(Color(0x88C8553D)),
                                    contentAlignment = Alignment.Center,
                                ) { Text("✓", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = picked.isNotEmpty() && picked.size < photos.size,
                onClick = { onSplit(picked.toList()) },
            ) { Text("나누기 (${picked.size}장)") }
        },
        dismissButton = { TextButton(onDismiss) { Text("취소") } },
    )
}

/** 사진 전체 화면: 두 손가락으로 확대·이동, 두 번 탭하면 확대/원래대로 */
@Composable
fun ZoomPhotoDialog(path: String, onClose: () -> Unit) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        var size by remember { mutableStateOf(IntSize.Zero) }
        fun clamp(o: Offset, s: Float): Offset {
            val maxX = size.width * (s - 1) / 2
            val maxY = size.height * (s - 1) / 2
            return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
        }
        Box(
            Modifier.fillMaxSize().background(Color.Black)
                .onSizeChanged { size = it }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { tap ->
                            if (scale > 1f) { scale = 1f; offset = Offset.Zero }
                            else {
                                scale = 2.5f
                                val center = Offset(size.width / 2f, size.height / 2f)
                                offset = clamp((center - tap) * 1.5f, 2.5f)
                            }
                        },
                    )
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val s = (scale * zoom).coerceIn(1f, 6f)
                        scale = s
                        offset = if (s == 1f) Offset.Zero else clamp(offset + pan, s)
                    }
                }
        ) {
            PhotoImage(
                path,
                Modifier.fillMaxSize().graphicsLayer {
                    scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
                },
                maxDim = 3000, contentScale = ContentScale.Fit,
            )
            IconButton(
                onClose,
                Modifier.align(Alignment.TopEnd).systemBarsPadding().padding(8.dp)
                    .clip(CircleShape).background(Color(0x88000000)),
            ) { Icon(Icons.Default.Close, "닫기", tint = Color.White) }
            if (scale == 1f) Text(
                "두 손가락으로 벌리면 확대돼요",
                Modifier.align(Alignment.BottomCenter).systemBarsPadding().padding(16.dp),
                color = Color(0xCCFFFFFF), fontSize = 13.sp,
            )
        }
    }
}
