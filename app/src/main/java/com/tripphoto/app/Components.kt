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
import com.naver.maps.map.NaverMapSdk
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
    val mapView = remember { MapView(context).apply { onCreate(null) } }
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
            points.size == 1 -> map.moveCamera(CameraUpdate.scrollAndZoomTo(points[0], 16.0))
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

/** 메모 입력/수정 화면: 위치(주소)와 내용 */
@Composable
fun MemoEditor(
    nearPath: String,
    farPath: String?,
    initialAddress: String,
    initialNote: String,
    coord: String,
    onCancel: () -> Unit,
    onSave: (address: String, note: String, continueShooting: Boolean) -> Unit,
    showContinue: Boolean,
) {
    var address by remember(initialAddress) { mutableStateOf(initialAddress) }
    var note by remember { mutableStateOf(initialNote) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(16.dp)
        ) {
            Text("메모 입력", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            Row {
                PhotoImage(nearPath, Modifier.weight(1f).height(150.dp), maxDim = 600)
                Spacer(Modifier.padding(4.dp))
                PhotoImage(farPath, Modifier.weight(1f).height(150.dp), maxDim = 600)
            }
            Row {
                Text("근경", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                Text("원경", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                address, { address = it }, Modifier.fillMaxWidth(),
                label = { Text("위치") }, supportingText = { Text(coord) }
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                note, { note = it }, Modifier.fillMaxWidth().height(140.dp),
                label = { Text("내용") }, placeholder = { Text("예: 배수로 균열, 보수 필요") }
            )
            Spacer(Modifier.height(16.dp))
            if (showContinue) {
                Button({ onSave(address, note, true) }, Modifier.fillMaxWidth()) { Text("저장하고 계속 촬영") }
                Spacer(Modifier.height(8.dp))
                OutlinedButton({ onSave(address, note, false) }, Modifier.fillMaxWidth()) { Text("저장하고 보기") }
            } else {
                Button({ onSave(address, note, false) }, Modifier.fillMaxWidth()) { Text("저장") }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onCancel, Modifier.fillMaxWidth()) { Text(if (showContinue) "사진 버리기" else "취소") }
        }
    }
}
