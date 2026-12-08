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
    focus: Record? = null,          // 이 기록 위치로 지도를 옮기고 표시를 강조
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

    LaunchedEffect(naverMap, records, showPath, focus?.id) {
        val map = naverMap ?: return@LaunchedEffect
        overlays.forEach { it.map = null }
        overlays.clear()
        val located = records.filter { it.hasLocation }
        val points = located.map { LatLng(it.lat!!, it.lng!!) }
        located.forEachIndexed { i, r ->
            val marker = Marker(points[i])
            if (located.size > 1) marker.captionText = "${i + 1}"
            if (focus != null && r.id == focus.id) {
                marker.iconTintColor = AColor.parseColor("#C8553D")
                marker.zIndex = 10
                marker.captionTextSize = 16f
            }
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
        val f = focus?.takeIf { it.hasLocation }
        when {
            f != null -> map.moveCamera(
                CameraUpdate.scrollAndZoomTo(LatLng(f.lat!!, f.lng!!), 16.0).animate(com.naver.maps.map.CameraAnimation.Easing)
            )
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

