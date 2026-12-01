package com.tripphoto.app

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Alignment
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import java.io.File

/** 한 지점 상세: 근경·원경 / 위치도 / 위치·내용 — PDF 한 쪽과 같은 배치 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    record: Record,
    repo: RecordRepository,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var fullPhoto by remember { mutableStateOf<String?>(null) }

    if (editing) {
        MemoEditor(
            nearPath = record.nearPath,
            farPath = record.farPath,
            initialAddress = record.address,
            showContinue = false,
            initial = record,
            onCancel = { editing = false },
            onSave = { m, _ ->
                // 표시 사진을 새로 만들었으면 예전 표시 사진은 지움 (원본은 유지)
                if (record.nearMarked != m.nearMarked) record.nearMarked?.let { File(it).delete() }
                if (record.farMarked != m.farMarked) record.farMarked?.let { File(it).delete() }
                repo.upsert(
                    record.copy(
                        address = m.address, note = m.title, tags = m.tags, customTag = m.customTag,
                        lat = m.lat, lng = m.lng,
                        accuracy = if (m.lat == record.lat && m.lng == record.lng) record.accuracy else null,
                        detail = m.detail, nearArrows = m.nearArrows, farArrows = m.farArrows,
                        nearMeasures = m.nearMeasures, farMeasures = m.farMeasures,
                        nearMarked = m.nearMarked, farMarked = m.farMarked,
                    )
                )
                editing = false
            },
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로") } },
                actions = {
                    IconButton({ editing = true }) { Icon(Icons.Default.Edit, "메모 수정") }
                    IconButton({
                        scope.launch {
                            try {
                                val f = Report.create(context, listOf(record))
                                Report.saveToGallery(context, f)
                                Report.share(context, f)
                            } catch (e: Exception) {
                                Toast.makeText(context, "이미지 생성 실패: ${e.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }) { Icon(Icons.Default.Share, "이미지로 공유") }
                    IconButton({ confirmDelete = true }) { Icon(Icons.Default.Delete, "삭제") }
                }
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(12.dp)) {
            // 상단 제목: 내용(제목) + 위치(도로명·지번 주소)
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
            Row {
                Column(Modifier.weight(1f)) {
                    Text("근경", style = MaterialTheme.typography.labelMedium)
                    PhotoImage(
                        record.nearShown,
                        Modifier.fillMaxWidth().aspectRatio(3f / 4f).frame().clickable { fullPhoto = record.nearShown }
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("원경", style = MaterialTheme.typography.labelMedium)
                    PhotoImage(
                        record.farShown,
                        Modifier.fillMaxWidth().aspectRatio(3f / 4f).frame().clickable { record.farShown?.let { fullPhoto = it } }
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("위치도", style = MaterialTheme.typography.labelMedium)
            NaverMapBox(listOf(record), Modifier.fillMaxWidth().height(260.dp).frame(), showPath = false)
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("이 기록을 삭제할까요?") },
            text = { Text("근경·원경 사진과 메모가 함께 지워지며 되돌릴 수 없습니다.") },
            confirmButton = {
                TextButton({ confirmDelete = false; repo.delete(record.id); onBack() }) { Text("삭제") }
            },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("취소") } }
        )
    }

    fullPhoto?.let { path ->
        Dialog({ fullPhoto = null }, DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black).clickable { fullPhoto = null }) {
                PhotoImage(path, Modifier.fillMaxSize(), maxDim = 2400, contentScale = ContentScale.Fit)
            }
        }
    }
}
