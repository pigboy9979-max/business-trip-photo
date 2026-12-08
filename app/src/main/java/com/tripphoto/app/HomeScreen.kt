package com.tripphoto.app

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.IconButton
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** 첫 화면: 날짜 선택 → 그날의 동선 지도 + 촬영 목록 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    records: List<Record>,
    onCamera: () -> Unit,
    onGallery: () -> Unit,
    onOpen: (String) -> Unit,
    onSettings: () -> Unit,
    repo: RecordRepository,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val days = records.map { it.day }.distinct().sortedDescending()
    var selectedDay by rememberSaveable { mutableStateOf<String?>(null) }
    val day = selectedDay?.takeIf { it in days } ?: days.firstOrNull()
    val dayRecords = records.filter { it.day == day }
    // 목록에서 고른 건: 위쪽 지도에 위치 표시. 한 번 더 누르거나 '상세 보기'로 상세 화면
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = dayRecords.find { it.id == selectedId }
    val listState = rememberLazyListState()
    // 합치기: 길게 눌러 여러 건 고르기
    val merging = remember { mutableStateListOf<String>() }
    var confirmMerge by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("출장 사진") },
                actions = {
                    ShareMenuButton(dayRecords, withLabel = true)
                    IconButton(onSettings) { Icon(Icons.Default.Settings, "설정") }
                }
            )
        },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ExtendedFloatingActionButton(
                    onClick = onGallery,
                    containerColor = Color.White,
                    contentColor = AppColors.Navy,
                    icon = { Icon(Icons.Default.Add, null) },
                    text = { Text("갤러리에서 가져오기") }
                )
                ExtendedFloatingActionButton(
                    onClick = onCamera,
                    containerColor = AppColors.Navy,
                    contentColor = Color.White,
                    icon = { Icon(Icons.Default.Add, null) },
                    text = { Text("촬영") }
                )
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (records.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text("아직 사진이 없습니다.\n아래 '촬영' 버튼으로 시작하세요.", style = MaterialTheme.typography.bodyLarge)
                }
                return@Column
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(days) { d ->
                    FilterChip(selected = d == day, onClick = { selectedDay = d; selectedId = null }, label = { Text(d) })
                }
            }
            NaverMapBox(
                dayRecords, Modifier.fillMaxWidth().height(260.dp),
                focus = selected,
                onMarkerClick = { m ->
                    selectedId = m.id
                    val idx = dayRecords.indexOfFirst { it.id == m.id }
                    if (idx >= 0) scope.launch { listState.animateScrollToItem(idx) }
                }
            )
            if (merging.isEmpty()) Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${day} · ${dayRecords.size}개 지점", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text("길게 누르면 여러 건 합치기", fontSize = 11.sp, color = Color(0xFF9AA4AF))
            } else Row(
                Modifier.fillMaxWidth().background(Color(0xFFFFF4EC)).padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${merging.size}건 선택", fontWeight = FontWeight.Bold, color = AppColors.Accent, modifier = Modifier.weight(1f))
                TextButton({ merging.clear() }) { Text("취소") }
                TextButton({ confirmMerge = true }, enabled = merging.size >= 2) { Text("한 건으로 합치기") }
            }
            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 96.dp)) {
                itemsIndexed(dayRecords, key = { _, r -> r.id }) { i, r ->
                    // 제목을 사진 위에. 사진은 작게, 누르면 그 건만 크게 + 지도에 위치 표시
                    val isSel = r.id == selectedId && merging.isEmpty()
                    val inMerge = r.id in merging
                    Column(
                        Modifier.fillMaxWidth()
                            .background(
                                when {
                                    inMerge -> Color(0xFFFFE3D3)
                                    isSel -> Color(0xFFFFF4EC)
                                    else -> Color.Transparent
                                }
                            )
                            .combinedClickable(
                                onClick = {
                                    when {
                                        merging.isNotEmpty() -> if (inMerge) merging.remove(r.id) else merging.add(r.id)
                                        isSel -> onOpen(r.id)
                                        else -> selectedId = r.id
                                    }
                                },
                                onLongClick = { if (!inMerge) merging.add(r.id) },
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (inMerge) "✓" else "${i + 1}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                                modifier = Modifier.clip(RoundedCornerShape(6.dp))
                                    .background(if (isSel || inMerge) AppColors.Accent else AppColors.Navy)
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                r.note.ifBlank { "(내용 없음)" }, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.Bold, fontSize = 16.sp, color = AppColors.Navy,
                            )
                            if (r.extraPaths.isNotEmpty()) Text("+${r.extraPaths.size}장 ", fontSize = 12.sp, color = AppColors.Accent)
                            Text(r.timeText, style = MaterialTheme.typography.labelMedium, color = Color.Gray)
                        }
                        if (isSel) {
                            Text(
                                r.address.ifBlank { "위치 미상" }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                fontSize = 13.sp, color = AppColors.SubText, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
                            )
                            Row(Modifier.fillMaxWidth().height(170.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                r.slots.forEach { (_, path) ->
                                    PhotoImage(path, Modifier.weight(1f).fillMaxHeight().frame(), maxDim = 700)
                                }
                            }
                            Text(
                                "지도에 표시됨 · 한 번 더 누르면 상세 보기 ›",
                                Modifier.fillMaxWidth().padding(top = 6.dp).clickable { onOpen(r.id) },
                                fontSize = 13.sp, fontWeight = FontWeight.Bold, color = AppColors.Accent,
                            )
                        } else Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            r.slots.forEach { (_, path) ->
                                PhotoImage(path, Modifier.size(56.dp).frame(), maxDim = 200)
                                Spacer(Modifier.width(4.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                r.address.ifBlank { "위치 미상" }, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                fontSize = 13.sp, color = AppColors.SubText, modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }

    if (confirmMerge) {
        AlertDialog(
            onDismissRequest = { confirmMerge = false },
            title = { Text("${merging.size}건을 한 건으로 합칠까요?") },
            text = { Text("가장 먼저 찍은 건에 나머지 건의 사진이 추가 사진으로 들어가고, 제목·메모는 이어 붙여요.") },
            confirmButton = {
                TextButton({
                    confirmMerge = false
                    val m = repo.merge(merging.toList())
                    merging.clear()
                    selectedId = m?.id
                }) { Text("합치기") }
            },
            dismissButton = { TextButton({ confirmMerge = false }) { Text("취소") } },
        )
    }
}
