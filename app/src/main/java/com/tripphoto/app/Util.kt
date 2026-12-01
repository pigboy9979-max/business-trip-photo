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
 * 좌표 → 한국어 주소 한 줄. 예) "파주시 경의로 1180 (와동동 1415)". 실패하면 빈 문자열.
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
        var road: org.json.JSONObject? = null; var jibun: org.json.JSONObject? = null
        for (i in 0 until results.length()) {
            val r = results.getJSONObject(i)
            when (r.optString("name")) {
                "roadaddr" -> road = r
                "addr" -> jibun = r
            }
        }
        val base = road ?: jibun ?: return ""
        val city = naverAreaName(base, 2)
        val roadPart = road?.let { r ->
            r.optJSONObject("land")?.let { land -> "${land.optString("name")} ${landNumber(land)}".trim() }
        }.orEmpty()
        val jibunPart = jibun?.let { r ->
            val dong = listOf(naverAreaName(r, 3), naverAreaName(r, 4)).filter { it.isNotBlank() }.joinToString(" ")
            val land = r.optJSONObject("land")
            val san = if (land?.optString("type") == "2") "산 " else ""
            listOf(dong, san + (land?.let { landNumber(it) } ?: "")).filter { it.isNotBlank() }.joinToString(" ")
        }.orEmpty()
        formatAddress(city, roadPart, jibunPart)
    } catch (e: Exception) {
        ""
    }
}

private fun naverAreaName(r: org.json.JSONObject, n: Int): String =
    r.optJSONObject("region")?.optJSONObject("area$n")?.optString("name").orEmpty().trim()

private fun landNumber(land: org.json.JSONObject): String =
    listOf(land.optString("number1"), land.optString("number2")).filter { it.isNotBlank() }.joinToString("-")

/** 예) 파주시 경의로 1180 (와동동 1415) — 도로명이 없으면 "파주시 와동동 1415" */
private fun formatAddress(city: String, road: String, jibun: String): String = when {
    road.isNotBlank() && jibun.isNotBlank() -> "$city $road ($jibun)"
    road.isNotBlank() -> "$city $road"
    else -> "$city $jibun"
}.trim()

/** 휴대폰 기본 지오코더: 여러 결과에서 도로명·지번을 골라 같은 형식으로 만듦 */
@Suppress("DEPRECATION")
private fun androidReverseGeocode(context: Context, lat: Double, lng: Double): String = try {
    val lines = Geocoder(context, Locale.KOREA).getFromLocation(lat, lng, 5).orEmpty()
        .mapNotNull { it.getAddressLine(0)?.removePrefix("대한민국 ")?.trim() }
        .filter { it.isNotBlank() }.distinct()
    val roadRe = Regex("""(로|길)\s*\d""")
    val provinceRe = Regex("""(도|특별시|광역시|특별자치시|특별자치도)$""")
    fun dropProvince(s: String) = s.split(" ").filter { it.isNotBlank() }
        .let { t -> if (t.isNotEmpty() && provinceRe.containsMatchIn(t[0])) t.drop(1) else t }
    val roadLine = lines.firstOrNull { roadRe.containsMatchIn(it) }
    val jibunLine = lines.firstOrNull { !roadRe.containsMatchIn(it) }
    if (roadLine == null && jibunLine == null) "" else {
        val roadTokens = roadLine?.let { dropProvince(it) }.orEmpty()
        val jibunTokens = jibunLine?.let { dropProvince(it) }.orEmpty()
        val city = (roadTokens.firstOrNull() ?: jibunTokens.firstOrNull()).orEmpty()
        val road = roadTokens.drop(1).joinToString(" ")
        val dongIdx = jibunTokens.indexOfFirst { Regex("""(동|리|가|읍|면)$""").containsMatchIn(it) }
        val jibun = if (dongIdx >= 0) jibunTokens.drop(dongIdx).joinToString(" ") else jibunTokens.drop(1).joinToString(" ")
        formatAddress(city, road, jibun)
    }
} catch (e: Exception) {
    ""
}

/**
 * 주소 글자 → 좌표. 예) "경의로 1180", "와동동 1415".
 * 네이버 지오코딩(현재 지도 중심 근처 우선), 실패하면 휴대폰 기본 지오코더. 못 찾으면 null.
 */
@Suppress("DEPRECATION")
suspend fun geocode(context: Context, query: String, nearLat: Double?, nearLng: Double?): Pair<Double, Double>? =
    withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext null
        val id = BuildConfig.NAVER_CLIENT_ID
        val secret = BuildConfig.NAVER_CLIENT_SECRET
        if (id.isNotBlank() && secret.isNotBlank()) {
            try {
                var url = "https://maps.apigw.ntruss.com/map-geocode/v2/geocode?query=" +
                    java.net.URLEncoder.encode(q, "UTF-8")
                if (nearLat != null && nearLng != null) url += "&coordinate=$nearLng,$nearLat"
                val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                conn.setRequestProperty("x-ncp-apigw-api-key-id", id)
                conn.setRequestProperty("x-ncp-apigw-api-key", secret)
                conn.connectTimeout = 6000; conn.readTimeout = 6000
                if (conn.responseCode == 200) {
                    val json = org.json.JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                    val first = json.optJSONArray("addresses")?.optJSONObject(0)
                    if (first != null) {
                        val x = first.optString("x").toDoubleOrNull()
                        val y = first.optString("y").toDoubleOrNull()
                        if (x != null && y != null) return@withContext y to x
                    }
                }
            } catch (_: Exception) {}
        }
        try {
            Geocoder(context, Locale.KOREA).getFromLocationName(q, 1)?.firstOrNull()?.let { it.latitude to it.longitude }
        } catch (_: Exception) {
            null
        }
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
