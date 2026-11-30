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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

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
            initialNote = record.note,
            coord = coordText(record.lat, record.lng),
            showContinue = false,
            onCancel = { editing = false },
            onSave = { addr, note, _ ->
                repo.upsert(record.copy(address = addr.trim(), note = note.trim()))
                editing = false
            },
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(record.dateTimeText) },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로") } },
                actions = {
                    IconButton({ editing = true }) { Icon(Icons.Default.Edit, "메모 수정") }
                    IconButton({
                        scope.launch {
                            try {
                                val f = Report.create(context, listOf(record))
                                Report.saveToDownloads(context, f)
                                Report.share(context, f)
                            } catch (e: Exception) {
                                Toast.makeText(context, "PDF 생성 실패: ${e.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }) { Icon(Icons.Default.Share, "PDF 보내기") }
                    IconButton({ confirmDelete = true }) { Icon(Icons.Default.Delete, "삭제") }
                }
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(12.dp)) {
            Row {
                Column(Modifier.weight(1f)) {
                    Text("근경", style = MaterialTheme.typography.labelMedium)
                    PhotoImage(
                        record.nearPath,
                        Modifier.fillMaxWidth().aspectRatio(3f / 4f).clickable { fullPhoto = record.nearPath }
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("원경", style = MaterialTheme.typography.labelMedium)
                    PhotoImage(
                        record.farPath,
                        Modifier.fillMaxWidth().aspectRatio(3f / 4f).clickable { record.farPath?.let { fullPhoto = it } }
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("위치도", style = MaterialTheme.typography.labelMedium)
            NaverMapBox(listOf(record), Modifier.fillMaxWidth().height(220.dp), showPath = false)
            Spacer(Modifier.height(12.dp))
            InfoRow("위치", record.address.ifBlank { "-" })
            InfoRow("좌표", coordText(record.lat, record.lng) + (record.accuracy?.let { " (±${it.toInt()}m)" } ?: ""))
            InfoRow("촬영", record.dateTimeText)
            InfoRow("내용", record.note.ifBlank { "-" })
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

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.padding(vertical = 6.dp)) {
        Text(label, Modifier.width(48.dp), fontWeight = FontWeight.Bold, color = Color.DarkGray)
        Text(value, Modifier.weight(1f))
    }
}
