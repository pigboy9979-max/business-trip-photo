package com.tripphoto.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * 앱을 열 때 GitHub Releases 의 최신 빌드를 확인해서, 지금보다 새 버전이면 받아서 설치하도록 안내.
 * 빌드 번호(build-N)를 앱의 versionCode 와 비교함.
 */
object Updater {
    /** 최신 릴리스를 확인할 공개 저장소 */
    private const val LATEST_URL =
        "https://api.github.com/repos/pigboy9979-max/business-trip-photo/releases/latest"

    data class Update(val build: Int, val name: String, val apkUrl: String)

    suspend fun check(): Update? = withContext(Dispatchers.IO) {
        try {
            val conn = URL(LATEST_URL).openConnection() as HttpURLConnection
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.connectTimeout = 6000; conn.readTimeout = 6000
            if (conn.responseCode != 200) return@withContext null
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val build = json.optString("tag_name").removePrefix("build-").toIntOrNull() ?: return@withContext null
            if (build <= BuildConfig.VERSION_CODE) return@withContext null
            val assets = json.optJSONArray("assets") ?: return@withContext null
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk") } ?: return@withContext null
            Update(build, json.optString("name"), apk.getString("browser_download_url"))
        } catch (e: Exception) {
            null
        }
    }

    /** APK 를 받아 앱 임시 폴더에 저장. progress: 0~1 */
    suspend fun download(context: Context, url: String, progress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val file = File(dir, "update.apk")
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = true
            conn.connectTimeout = 10000; conn.readTimeout = 20000
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) progress(done.toFloat() / total)
                    }
                }
            }
            file
        }

    /** 설치 화면 열기. '이 출처 허용'이 꺼져 있으면 설정 화면으로 안내. */
    fun install(context: Context, file: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
        return true
    }
}

/** 앱 시작 시 한 번 확인하고, 새 버전이 있으면 알림 창을 띄움 */
@Composable
fun UpdateChecker() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var update by remember { mutableStateOf<Updater.Update?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var downloaded by remember { mutableStateOf<File?>(null) }

    LaunchedEffect(Unit) { update = Updater.check() }

    val u = update ?: return
    AlertDialog(
        onDismissRequest = { if (!downloading) update = null },
        title = { Text("새 버전이 있어요") },
        text = {
            Column {
                Text("${u.name.ifBlank { "빌드 ${u.build}" }}\n지금 버전: 빌드 ${BuildConfig.VERSION_CODE}\n\n사진과 메모는 그대로 유지됩니다.")
                if (downloading) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    )
                }
                if (downloaded != null) {
                    Text(
                        "설치 화면이 안 뜨면 '이 출처 허용'을 켠 뒤 다시 [설치]를 눌러 주세요.",
                        Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !downloading,
                onClick = {
                    downloaded?.let { Updater.install(context, it); return@TextButton }
                    downloading = true
                    scope.launch {
                        try {
                            val f = Updater.download(context, u.apkUrl) { progress = it }
                            downloaded = f
                            Updater.install(context, f)
                        } catch (e: Exception) {
                            Toast.makeText(context, "받기 실패: ${e.message}", Toast.LENGTH_LONG).show()
                        } finally {
                            downloading = false
                        }
                    }
                },
            ) { Text(if (downloaded != null) "설치" else if (downloading) "받는 중…" else "업데이트") }
        },
        dismissButton = {
            TextButton(enabled = !downloading, onClick = { update = null }) { Text("나중에") }
        },
    )
}
