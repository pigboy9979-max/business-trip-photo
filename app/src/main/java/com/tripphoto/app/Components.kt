package com.tripphoto.app

import android.graphics.Bitmap
import android.graphics.Color as AColor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.naver.maps.geometry.LatLng
import com.naver.maps.geometry.LatLngBounds
import com.naver.maps.map.CameraUpdate
import com.naver.maps.map.MapView
import com.naver.maps.map.NaverMap
import com.naver.maps.map.NaverMapOptions
import com.naver.maps.map.NaverMapSdk
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.launch
import java.io.File
import com.naver.maps.map.overlay.Marker
import com.naver.maps.map.overlay.Overlay
import com.naver.maps.map.overlay.PathOverlay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 파일 경로의 사진을 표시 (백그라운드에서 줄여서 불러옴) */
@Composable
fun PhotoImage(
    path: String?,
    modifier: Modifier = Modifier,
    maxDim: Int = 1200,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val bitmap by produceState<Bitmap?>(null, path) {
        value = path?.let { withContext(Dispatchers.IO) { loadBitmap(it, maxDim) } }
    }
    Box(modifier.background(Color(0xFFE6E6E6)), contentAlignment = Alignment.Center) {
        val b = bitmap
        if (b != null) {
            Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = contentScale)
        } else {
            Text(if (path == null) "사진 없음" else "", color = Color.Gray)
        }
    }
}

/** 네이버 지도: 촬영 지점 마커(번호) + 시간순 동선 */
@Composable
fun NaverMapBox(
    records: List<Record>,
    modifier: Modifier = Modifier,
    showPath: Boolean = true,
    onMarkerClick: (Record) -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // TextureView 사용: 둥근 테두리 안으로 지도가 잘리도록
    val mapView = remember { MapView(context, NaverMapOptions().useTextureView(true)).apply { onCreate(null) } }
    var naverMap by remember { mutableStateOf<NaverMap?>(null) }
    val overlays = remember { mutableListOf<Overlay>() }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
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
    // 지도 인증 실패 시 원인을 화면에 표시 (키·패키지 이름 문제 확인용)
    var authError by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) {
        val sdk = NaverMapSdk.getInstance(context)
        sdk.setOnAuthFailedListener { e ->
            authError = "지도 인증 실패 (${e.errorCode})\n${e.message ?: ""}"
        }
        onDispose { sdk.setOnAuthFailedListener(null) }
    }
    LaunchedEffect(Unit) {
        if (BuildConfig.NAVER_CLIENT_ID.isBlank()) authError = "지도 키가 앱에 들어 있지 않습니다"
        mapView.getMapAsync { naverMap = it }
    }

    LaunchedEffect(naverMap, records, showPath) {
        val map = naverMap ?: return@LaunchedEffect
        overlays.forEach { it.map = null }
        overlays.clear()
        val located = records.filter { it.hasLocation }
        val points = located.map { LatLng(it.lat!!, it.lng!!) }
        located.forEachIndexed { i, r ->
            val marker = Marker(points[i])
            if (located.size > 1) marker.captionText = "${i + 1}"
            marker.onClickListener = Overlay.OnClickListener { onMarkerClick(r); true }
            marker.map = map
            overlays += marker
        }
        if (showPath && points.size >= 2) {
            val path = PathOverlay()
            path.coords = points
            path.width = 12
            path.color = AColor.parseColor("#2E6BE6")
            path.outlineWidth = 2
            path.map = map
            overlays += path
        }
        when {
            points.size == 1 -> map.moveCamera(CameraUpdate.scrollAndZoomTo(points[0], 14.5))
            points.size > 1 -> map.moveCamera(CameraUpdate.fitBounds(LatLngBounds.from(points), 120))
        }
    }

    Box(modifier) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
        authError?.let {
            Text(
                it,
                Modifier.align(Alignment.Center).background(Color(0xEEFFFFFF)).padding(8.dp),
                color = Color.Red,
            )
        }
        if (authError == null && records.none { it.hasLocation }) {
            Text(
                "위치 정보가 있는 사진이 없습니다",
                Modifier.align(Alignment.Center).background(Color(0xCCFFFFFF)).padding(8.dp)
            )
        }
    }
}

/** 사진·지도 공통 테두리: 얇은 회색 선 + 살짝 둥근 모서리 */
private val FrameShape = RoundedCornerShape(8.dp)
fun Modifier.frame(): Modifier = this.clip(FrameShape).border(1.dp, Color(0xFFC8C8C8), FrameShape)

/** 메모 입력 결과 */
data class MemoResult(
    val address: String,
    val tags: List<String>,
    val customTag: String,
    val detail: String,
    val nearArrows: List<Arrow>,
    val farArrows: List<Arrow>,
    val nearMarked: String?,
    val farMarked: String?,
) {
    val title: String get() = WorkItems.title(tags, customTag)
}

/** 메모 입력/수정 화면: 사진 표시, 위치, 작업 항목, 상세 메모 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MemoEditor(
    nearPath: String,
    farPath: String?,
    initialAddress: String,
    coord: String,
    onCancel: () -> Unit,
    onSave: (result: MemoResult, continueShooting: Boolean) -> Unit,
    showContinue: Boolean,
    initial: Record? = null,
) {
    val scope = rememberCoroutineScope()
    var address by remember(initialAddress) { mutableStateOf(initialAddress) }
    // 예전 기록(키워드 없이 제목만 있는 것)은 제목을 '기타'로 옮겨 그대로 유지
    val selected = remember {
        mutableStateListOf<String>().apply { initial?.tags?.let { addAll(it) } }
    }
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
    var nearMarked by remember { mutableStateOf(initial?.nearMarked) }
    var farMarked by remember { mutableStateOf(initial?.farMarked) }
    val createdFiles = remember { mutableListOf<File>() }   // 이번 편집에서 새로 만든 표시 사진
    var editing by remember { mutableStateOf<String?>(null) }  // "near" / "far"
    var rendering by remember { mutableStateOf(false) }

    fun result() = MemoResult(address.trim(), WorkItems.all.filter { it in selected }, custom.trim(), detail.trim(),
        nearArrows, farArrows, nearMarked, farMarked)
    fun cancel() { createdFiles.forEach { it.delete() }; onCancel() }

    val which = editing
    if (which != null) {
        val src = if (which == "near") nearPath else farPath ?: return
        ArrowEditor(
            path = src,
            initial = if (which == "near") nearArrows else farArrows,
            onCancel = { editing = null },
            onDone = { arrows ->
                editing = null
                rendering = true
                scope.launch {
                    val out = if (arrows.isEmpty()) null else renderMarked(
                        src, arrows, File(File(src).parentFile, "mark_${which}_${System.currentTimeMillis()}.jpg")
                    )
                    out?.let { createdFiles += it }
                    if (which == "near") {
                        nearMarked?.let { old -> createdFiles.find { it.path == old }?.let { it.delete(); createdFiles.remove(it) } }
                        nearArrows = arrows; nearMarked = out?.path
                    } else {
                        farMarked?.let { old -> createdFiles.find { it.path == old }?.let { it.delete(); createdFiles.remove(it) } }
                        farArrows = arrows; farMarked = out?.path
                    }
                    rendering = false
                }
            },
        )
        return
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(16.dp)
        ) {
            Text("메모 입력", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            Row {
                PhotoImage(
                    nearMarked ?: nearPath,
                    Modifier.weight(1f).height(150.dp).frame().clickable(enabled = !rendering) { editing = "near" },
                    maxDim = 600,
                )
                Spacer(Modifier.width(8.dp))
                PhotoImage(
                    farMarked ?: farPath,
                    Modifier.weight(1f).height(150.dp).frame()
                        .clickable(enabled = farPath != null && !rendering) { editing = "far" },
                    maxDim = 600,
                )
            }
            Row {
                Text("근경", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                Text("원경", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (rendering) CircularProgressIndicator(Modifier.height(16.dp).width(16.dp))
                Text(
                    if (rendering) "  화살표 그리는 중…" else "사진을 누르면 빨간 화살표로 표시할 수 있어요",
                    style = MaterialTheme.typography.bodySmall, color = Color.Gray,
                )
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                address, { address = it }, Modifier.fillMaxWidth(),
                label = { Text("위치") }, supportingText = { Text(coord) }
            )
            Spacer(Modifier.height(8.dp))
            Text("작업 항목 (여러 개 선택)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            WorkItems.groups.forEach { (group, items) ->
                Text(group, style = MaterialTheme.typography.labelMedium, color = Color.Gray, modifier = Modifier.padding(top = 6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items.forEach { item ->
                        FilterChip(
                            selected = item in selected,
                            onClick = { if (item in selected) selected.remove(item) else selected.add(item) },
                            label = { Text(item) },
                        )
                    }
                }
            }
            OutlinedTextField(
                custom, { custom = it }, Modifier.fillMaxWidth().padding(top = 6.dp),
                label = { Text("기타 (직접 입력)") }, singleLine = true,
            )
            val title = WorkItems.title(selected, custom)
            Text(
                "제목: " + title.ifBlank { "(작업 항목을 골라 주세요)" },
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 6.dp)
            )
            OutlinedTextField(
                detail, { detail = it }, Modifier.fillMaxWidth().height(140.dp),
                label = { Text("상세 메모") }, placeholder = { Text("예: 가로 1m 포트홀, 우천 시 물고임 심함") }
            )
            Spacer(Modifier.height(16.dp))
            if (showContinue) {
                Button({ onSave(result(), true) }, Modifier.fillMaxWidth(), enabled = !rendering) { Text("저장하고 계속 촬영") }
                Spacer(Modifier.height(8.dp))
                OutlinedButton({ onSave(result(), false) }, Modifier.fillMaxWidth(), enabled = !rendering) { Text("저장하고 보기") }
            } else {
                Button({ onSave(result(), false) }, Modifier.fillMaxWidth(), enabled = !rendering) { Text("저장") }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton({ cancel() }, Modifier.fillMaxWidth()) { Text(if (showContinue) "사진 버리기" else "취소") }
        }
    }
}
