package com.tripphoto.app

import android.Manifest
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

private class Imported(
    val near: File, val far: File?, val lat: Double?, val lng: Double?, val time: Long, val address: String,
)

/**
 * 갤러리에서 사진 가져오기: 두 장 고르면 첫 장=근경, 둘째=원경 (한 장이면 원경 빈칸).
 * 사진 속 위치(EXIF)로 주소·위치도를 채우고, 없으면 빈칸(지도에서 직접 지정 가능).
 */
@Composable
fun GalleryImport(
    repo: RecordRepository,
    onBack: () -> Unit,
    onOpenRecord: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var imported by remember { mutableStateOf<Imported?>(null) }
    var working by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isEmpty()) { onBack(); return@rememberLauncherForActivityResult }
        working = true
        scope.launch {
            imported = try { importPhotos(context, repo, uris.take(2)) } catch (e: Exception) { null }
            working = false
            if (imported == null) onBack()
        }
    }
    // 사진 속 위치를 읽으려면 '사진 위치 정보' 권한이 필요 (안드로이드 10 이상)
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        picker.launch("image/*")
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            !context.hasPermission(Manifest.permission.ACCESS_MEDIA_LOCATION)
        ) permission.launch(Manifest.permission.ACCESS_MEDIA_LOCATION)
        else picker.launch("image/*")
    }

    val cur = imported
    if (cur == null) {
        Column(
            Modifier.fillMaxSize().background(AppColors.Background).padding(32.dp),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (working) {
                CircularProgressIndicator()
                Text("사진을 가져오는 중…", Modifier.padding(top = 12.dp), color = AppColors.Navy)
            } else {
                Text("근경, 원경 순서로 사진 두 장을 골라 주세요", color = AppColors.Navy)
            }
        }
        return
    }

    MemoEditor(
        nearPath = cur.near.path,
        farPath = cur.far?.path,
        initialAddress = cur.address,
        initialLat = cur.lat,
        initialLng = cur.lng,
        showContinue = false,
        onCancel = { cur.near.delete(); cur.far?.delete(); onBack() },
        onSave = { m, _ ->
            val r = Record(
                id = UUID.randomUUID().toString(),
                time = cur.time,
                lat = m.lat, lng = m.lng, accuracy = null,
                address = m.address, note = m.title,
                nearPath = cur.near.path, farPath = cur.far?.path,
                tags = m.tags, customTag = m.customTag, detail = m.detail,
                nearArrows = m.nearArrows, farArrows = m.farArrows,
                    nearMeasures = m.nearMeasures, farMeasures = m.farMeasures,
                nearMarked = m.nearMarked, farMarked = m.farMarked,
            )
            repo.upsert(r)
            onOpenRecord(r.id)
        },
    )
}

private suspend fun importPhotos(context: Context, repo: RecordRepository, uris: List<Uri>): Imported =
    withContext(Dispatchers.IO) {
        val files = uris.mapIndexed { i, uri -> copyOriginal(context, uri, repo.newPhotoFile(if (i == 0) "near" else "far_$i")) }
        files.forEach { PhotoFiles.shrink(it) }   // 1MB 이하로
        var lat: Double? = null; var lng: Double? = null; var time: Long? = null
        for (f in files) {
            try {
                val exif = ExifInterface(f.path)
                if (lat == null) exif.latLong?.let { lat = it[0]; lng = it[1] }
                if (time == null) {
                    val s = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                        ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                    time = s?.let {
                        try { java.text.SimpleDateFormat("yyyy:MM:dd HH:mm:ss", java.util.Locale.US).parse(it)?.time }
                        catch (_: Exception) { null }
                    }
                }
            } catch (_: Exception) {}
        }
        val address = if (lat != null && lng != null) reverseGeocode(context, lat!!, lng!!) else ""
        Imported(files[0], files.getOrNull(1), lat, lng, time ?: System.currentTimeMillis(), address)
    }

/** 위치 정보가 지워지지 않은 원본으로 복사 (가능할 때) */
private fun copyOriginal(context: Context, uri: Uri, out: File): File {
    val original = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.setRequireOriginal(uri) else uri
    } catch (_: Exception) { uri }
    val input = try { context.contentResolver.openInputStream(original) } catch (_: Exception) { null }
        ?: context.contentResolver.openInputStream(uri) ?: error("사진을 열 수 없습니다")
    input.use { i -> out.outputStream().use { i.copyTo(it) } }
    return out
}
