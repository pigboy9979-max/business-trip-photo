package com.tripphoto.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.location.Geocoder
import android.location.Location
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

fun Context.hasPermission(p: String) =
    ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

suspend fun <T> ListenableFuture<T>.await(context: Context): T =
    suspendCancellableCoroutine { cont ->
        addListener({
            try {
                cont.resume(get())
            } catch (e: Exception) {
                cont.resumeWithException(e.cause ?: e)
            }
        }, ContextCompat.getMainExecutor(context))
    }

/** GPS 위치를 2초 간격으로 계속 받아오는 상태값 */
@SuppressLint("MissingPermission")
@Composable
fun rememberLocation(): State<Location?> {
    val context = LocalContext.current
    val state = remember { mutableStateOf<Location?>(null) }
    DisposableEffect(Unit) {
        if (!context.hasPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) &&
            !context.hasPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)
        ) return@DisposableEffect onDispose { }

        val client = LocationServices.getFusedLocationProviderClient(context)
        client.lastLocation.addOnSuccessListener { if (it != null && state.value == null) state.value = it }
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { state.value = it }
            }
        }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000L).build()
        client.requestLocationUpdates(request, callback, Looper.getMainLooper())
        onDispose { client.removeLocationUpdates(callback) }
    }
    return state
}

/**
 * 좌표 → 한국어 주소. "도로명 주소\n지번 주소" 두 줄로 돌려줌(있는 것만). 실패하면 빈 문자열.
 * 네이버 키가 있으면 네이버 역지오코딩(도로명·지번 모두 제공), 없거나 실패하면 휴대폰 기본 지오코더 사용.
 */
suspend fun reverseGeocode(context: Context, lat: Double, lng: Double): String =
    withContext(Dispatchers.IO) {
        naverReverseGeocode(lat, lng).ifBlank { androidReverseGeocode(context, lat, lng) }
    }

private fun naverReverseGeocode(lat: Double, lng: Double): String {
    val id = BuildConfig.NAVER_CLIENT_ID
    val secret = BuildConfig.NAVER_CLIENT_SECRET
    if (id.isBlank() || secret.isBlank()) return ""
    return try {
        val url = java.net.URL(
            "https://maps.apigw.ntruss.com/map-reversegeocode/v2/gc" +
                "?coords=$lng,$lat&orders=roadaddr,addr&output=json"
        )
        val conn = url.openConnection() as java.net.HttpURLConnection
        conn.setRequestProperty("x-ncp-apigw-api-key-id", id)
        conn.setRequestProperty("x-ncp-apigw-api-key", secret)
        conn.connectTimeout = 6000; conn.readTimeout = 6000
        if (conn.responseCode != 200) return ""
        val json = org.json.JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        val results = json.optJSONArray("results") ?: return ""
        var road = ""; var jibun = ""
        for (i in 0 until results.length()) {
            val r = results.getJSONObject(i)
            when (r.optString("name")) {
                "roadaddr" -> road = naverRoadAddress(r)
                "addr" -> jibun = naverJibunAddress(r)
            }
        }
        listOf(road, jibun).filter { it.isNotBlank() }.joinToString("\n")
    } catch (e: Exception) {
        ""
    }
}

private fun naverArea(r: org.json.JSONObject): String {
    val region = r.optJSONObject("region") ?: return ""
    return (1..4).mapNotNull { region.optJSONObject("area$it")?.optString("name") }
        .filter { it.isNotBlank() }.joinToString(" ")
}

private fun naverRoadAddress(r: org.json.JSONObject): String {
    val land = r.optJSONObject("land") ?: return ""
    val areaNames = r.optJSONObject("region")?.let { region ->
        (1..2).mapNotNull { region.optJSONObject("area$it")?.optString("name") }.filter { it.isNotBlank() }
    } ?: emptyList()
    val num = listOf(land.optString("number1"), land.optString("number2")).filter { it.isNotBlank() }.joinToString("-")
    val building = land.optJSONObject("addition0")?.optString("value").orEmpty()
    val base = (areaNames + land.optString("name") + num).filter { it.isNotBlank() }.joinToString(" ")
    return if (building.isNotBlank()) "$base ($building)" else base
}

private fun naverJibunAddress(r: org.json.JSONObject): String {
    val land = r.optJSONObject("land") ?: return ""
    val num = listOf(land.optString("number1"), land.optString("number2")).filter { it.isNotBlank() }.joinToString("-")
    val san = if (land.optString("type") == "2") "산 " else ""
    return listOf(naverArea(r), san + num).filter { it.isNotBlank() }.joinToString(" ")
}

/** 휴대폰 기본 지오코더: 여러 결과 중 도로명·지번을 하나씩 골라 냄 */
@Suppress("DEPRECATION")
private fun androidReverseGeocode(context: Context, lat: Double, lng: Double): String = try {
    val lines = Geocoder(context, Locale.KOREA).getFromLocation(lat, lng, 5).orEmpty()
        .mapNotNull { it.getAddressLine(0)?.removePrefix("대한민국 ")?.trim() }
        .filter { it.isNotBlank() }.distinct()
    val roadRe = Regex("""(로|길)\s*\d""")
    val road = lines.firstOrNull { roadRe.containsMatchIn(it) }
    val jibun = lines.firstOrNull { !roadRe.containsMatchIn(it) }
    listOfNotNull(road, jibun).ifEmpty { lines.take(1) }.joinToString("\n")
} catch (e: Exception) {
    ""
}

fun coordText(lat: Double?, lng: Double?): String =
    if (lat == null || lng == null) "위치 정보 없음"
    else String.format(Locale.US, "%.6f, %.6f", lat, lng)

/** 사진을 지정 크기 이하로 줄여서, 촬영 방향(EXIF)대로 회전해 불러옴 */
fun loadBitmap(path: String, maxDim: Int): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= maxDim || bounds.outHeight / (sample * 2) >= maxDim) sample *= 2
    val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    val degrees = when (ExifInterface(path).getAttributeInt(
        ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
    )) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }
    if (bmp == null || degrees == 0f) bmp
    else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(degrees) }, true)
} catch (e: Exception) {
    null
}
