package com.tripphoto.app

import android.view.OrientationEventListener
import android.view.Surface
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.Dispatchers

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.location.Location
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.atan

private class Shot(val near: File, val far: File?, val location: Location?, val time: Long)

/**
 * 촬영 화면.
 * 셔터 한 번 → ① 근경(현재 배율) ② 초광각으로 자동 전환해 원경 → 메모 입력.
 * 초광각을 쓸 수 없는 폰은 "물러서서 원경 한 장 더" 안내.
 */
@Composable
fun CameraScreen(
    repo: RecordRepository,
    onBack: () -> Unit,
    onOpenRecord: (String) -> Unit,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val location by rememberLocation()

    var address by remember { mutableStateOf("") }
    val roundedKey = location?.let { "%.4f,%.4f".format(it.latitude, it.longitude) }
    LaunchedEffect(roundedKey) {
        location?.let { address = reverseGeocode(context, it.latitude, it.longitude) }
    }

    val previewView = remember { PreviewView(context) }
    val preview = remember { Preview.Builder().build() }
    val imageCapture = remember {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
    }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }

    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var pendingNear by remember { mutableStateOf<Shot?>(null) }   // 원경 수동 촬영 대기
    var shot by remember { mutableStateOf<Shot?>(null) }          // 메모 입력 대기

    // 화면은 세로 고정이라, 폰을 눕혀 찍은 사진도 바로 보이도록 실제 폰 방향을 카메라에 알려 줌
    DisposableEffect(Unit) {
        val listener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(o: Int) {
                if (o == OrientationEventListener.ORIENTATION_UNKNOWN) return
                imageCapture.targetRotation = when (o) {
                    in 45 until 135 -> Surface.ROTATION_270
                    in 135 until 225 -> Surface.ROTATION_180
                    in 225 until 315 -> Surface.ROTATION_90
                    else -> Surface.ROTATION_0
                }
            }
        }
        if (listener.canDetectOrientation()) listener.enable()
        onDispose { listener.disable() }
    }

    LaunchedEffect(Unit) {
        val p = ProcessCameraProvider.getInstance(context).await(context)
        preview.surfaceProvider = previewView.surfaceProvider
        provider = p
        camera = bindBack(p, owner, preview, imageCapture)
    }

    fun shutter() {
        val p = provider ?: return
        val cam = camera ?: return
        if (busy) return
        busy = true
        scope.launch {
            try {
                val loc = location
                val waiting = pendingNear
                if (waiting != null) {
                    // 수동 원경 촬영
                    val far = capture(context, imageCapture, repo.newPhotoFile("far"), loc ?: waiting.location)
                    pendingNear = null
                    shot = Shot(waiting.near, far, waiting.location ?: loc, waiting.time)
                    return@launch
                }
                status = "근경 촬영 중…"
                val time = System.currentTimeMillis()
                val near = capture(context, imageCapture, repo.newPhotoFile("near"), loc)

                status = "원경 촬영 중… 그대로 들고 계세요"
                val far = captureWide(context, p, owner, cam, preview, imageCapture, repo, loc) { camera = it }
                if (far != null) {
                    shot = Shot(near, far, loc, time)
                } else {
                    pendingNear = Shot(near, null, loc, time)
                }
            } catch (e: Exception) {
                status = "촬영 실패: ${e.message}"
                delay(2000)
            } finally {
                status = null
                busy = false
            }
        }
    }

    val current = shot
    if (current != null) {
        MemoEditor(
            nearPath = current.near.path,
            farPath = current.far?.path,
            initialAddress = address,
            initialLat = current.location?.latitude,
            initialLng = current.location?.longitude,
            showContinue = true,
            onCancel = {
                current.near.delete(); current.far?.delete(); shot = null
            },
            onSave = { m, keepShooting ->
                val r = Record(
                    id = UUID.randomUUID().toString(),
                    time = current.time,
                    lat = m.lat,
                    lng = m.lng,
                    accuracy = if (m.lat == current.location?.latitude) current.location?.accuracy else null,
                    address = m.address,
                    note = m.title,
                    nearPath = current.near.path,
                    farPath = current.far?.path,
                    tags = m.tags,
                    customTag = m.customTag,
                    detail = m.detail,
                    nearArrows = m.nearArrows,
                    farArrows = m.farArrows,
                    nearMeasures = m.nearMeasures, farMeasures = m.farMeasures,
                    nearMarked = m.nearMarked,
                    farMarked = m.farMarked,
                )
                repo.upsert(r)
                // 휴대폰 갤러리에도 원본 사진(근경·원경)을 남김
                scope.launch(Dispatchers.IO) {
                    PhotoFiles.shrink(current.near)               // 1MB 이하로
                    current.far?.let { PhotoFiles.shrink(it) }
                    PhotoFiles.saveOriginal(context, current.near)
                    current.far?.let { PhotoFiles.saveOriginal(context, it) }
                }
                shot = null
                if (!keepShooting) onOpenRecord(r.id)
            },
        )
        return
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView({ previewView }, Modifier.fillMaxSize())

        // 상단: 현재 위치
        Column(
            Modifier.fillMaxWidth().systemBarsPadding().background(Color(0x99000000)).padding(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로", tint = Color.White) }
                Column {
                    Text(
                        if (location == null) "위치 확인 중…" else address.ifBlank { "주소 확인 중…" },
                        color = Color.White, fontSize = 15.sp
                    )
                    location?.let {
                        Text(
                            coordText(it.latitude, it.longitude) + "  (±${it.accuracy.toInt()}m)",
                            color = Color(0xFFCCCCCC), fontSize = 12.sp
                        )
                    }
                }
            }
        }

        // 안내 메시지
        val msg = status ?: if (pendingNear != null)
            "이 폰은 초광각 자동 전환이 안 됩니다.\n몇 걸음 물러나서 주변이 보이게 원경을 한 장 더 찍어주세요."
        else null
        if (msg != null) {
            Text(
                msg, color = Color.White,
                modifier = Modifier.align(Alignment.Center).background(Color(0xAA000000)).padding(16.dp)
            )
        }

        // 하단: 배율 + 셔터
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().systemBarsPadding().padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (pendingNear == null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1f, 2f, 3f).forEach { z ->
                        FilterChip(
                            selected = zoom == z,
                            onClick = { zoom = z; camera?.cameraControl?.setZoomRatio(z) },
                            label = { Text("${z.toInt()}x", color = Color.White) }
                        )
                    }
                }
                Text("근경 배율", color = Color.White, fontSize = 12.sp)
            } else {
                Text(
                    "원경 건너뛰기", color = Color.White,
                    modifier = Modifier.clickable {
                        pendingNear?.let { shot = it }
                        pendingNear = null
                    }.padding(8.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier.size(78.dp).border(4.dp, Color.White, CircleShape).padding(8.dp)
                    .background(if (pendingNear != null) Color(0xFF4FC3F7) else Color.White, CircleShape)
                    .clickable(enabled = !busy) { shutter() },
                contentAlignment = Alignment.Center
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(32.dp))
            }
            Text(
                if (pendingNear != null) "원경 촬영" else "근경+원경 촬영",
                color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

private fun bindBack(
    p: ProcessCameraProvider, owner: LifecycleOwner, preview: Preview, ic: ImageCapture,
): Camera {
    p.unbindAll()
    return p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, ic)
}

private suspend fun capture(context: Context, ic: ImageCapture, file: File, loc: Location?): File =
    suspendCancellableCoroutine { cont ->
        val meta = ImageCapture.Metadata().apply { location = loc }   // 사진 파일(EXIF)에도 GPS 기록
        val opts = ImageCapture.OutputFileOptions.Builder(file).setMetadata(meta).build()
        ic.takePicture(opts, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) = cont.resume(file)
            override fun onError(exception: ImageCaptureException) = cont.resumeWithException(exception)
        })
    }

/**
 * 원경 자동 촬영. 방법 1: 기본 카메라의 배율을 1배 미만(초광각)으로 내림.
 * 방법 2: 초광각 카메라가 별도로 열려 있으면 그 카메라로 전환.
 * 둘 다 안 되면 null.
 */
private suspend fun captureWide(
    context: Context,
    p: ProcessCameraProvider,
    owner: LifecycleOwner,
    cam: Camera,
    preview: Preview,
    ic: ImageCapture,
    repo: RecordRepository,
    loc: Location?,
    onRebind: (Camera) -> Unit,
): File? {
    val zs = cam.cameraInfo.zoomState.value
    val original = zs?.zoomRatio ?: 1f
    val min = zs?.minZoomRatio ?: 1f
    if (min < 0.95f) {
        cam.cameraControl.setZoomRatio(min).await(context)
        delay(700) // 렌즈 전환과 노출 안정화 대기
        try {
            return capture(context, ic, repo.newPhotoFile("far"), loc)
        } finally {
            cam.cameraControl.setZoomRatio(original)
        }
    }
    val wide = findWideSelector(p, cam.cameraInfo) ?: return null
    return try {
        p.unbindAll()
        p.bindToLifecycle(owner, wide, preview, ic)
        delay(1200)
        capture(context, ic, repo.newPhotoFile("far"), loc)
    } catch (e: Exception) {
        null
    } finally {
        val back = bindBack(p, owner, preview, ic)
        back.cameraControl.setZoomRatio(original)
        onRebind(back)
    }
}

@OptIn(ExperimentalCamera2Interop::class)
private fun findWideSelector(p: ProcessCameraProvider, current: CameraInfo): CameraSelector? {
    fun fov(info: CameraInfo): Float? = try {
        val c = Camera2CameraInfo.from(info)
        val focal = c.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.minOrNull()
        val size = c.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        if (focal == null || size == null || focal <= 0f) null
        else (2 * atan(size.width / (2 * focal))).toFloat()
    } catch (e: Exception) {
        null
    }
    val currentId = Camera2CameraInfo.from(current).cameraId
    val currentFov = fov(current) ?: return null
    val target = p.availableCameraInfos
        .filter { it.lensFacing == CameraSelector.LENS_FACING_BACK }
        .filter { Camera2CameraInfo.from(it).cameraId != currentId }
        .mapNotNull { info -> fov(info)?.let { info to it } }
        .filter { it.second > currentFov * 1.25f }
        .maxByOrNull { it.second }?.first ?: return null
    val targetId = Camera2CameraInfo.from(target).cameraId
    return CameraSelector.Builder()
        .addCameraFilter { infos -> infos.filter { Camera2CameraInfo.from(it).cameraId == targetId } }
        .build()
}
