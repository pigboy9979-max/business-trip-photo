package com.tripphoto.app

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repo = RecordRepository.get(this)
        setContent {
            AppTheme {
                Surface {
                    App(repo)
                    UpdateChecker()
                }
            }
        }
    }
}

private sealed interface Screen {
    data object Home : Screen
    data object Camera : Screen
    data object Gallery : Screen
    data object Settings : Screen
    data class Detail(val id: String) : Screen
}

private val PERMISSIONS = arrayOf(
    Manifest.permission.CAMERA,
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION,
)

@Composable
private fun App(repo: RecordRepository) {
    val context = LocalContext.current
    val records by repo.records.collectAsState()
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    var permissionTick by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permissionTick++
    }
    LaunchedEffect(Unit) {
        if (PERMISSIONS.any { !context.hasPermission(it) }) launcher.launch(PERMISSIONS)
    }

    BackHandler(enabled = screen != Screen.Home) { screen = Screen.Home }

    when (val s = screen) {
        Screen.Home -> HomeScreen(
            records = records,
            onCamera = { screen = Screen.Camera },
            onGallery = { screen = Screen.Gallery },
            onOpen = { screen = Screen.Detail(it) },
            onSettings = { screen = Screen.Settings },
            repo = repo,
        )
        Screen.Settings -> SettingsScreen(onBack = { screen = Screen.Home })
        Screen.Gallery -> GalleryImport(
            repo = repo,
            onBack = { screen = Screen.Home },
            onOpenRecord = { screen = Screen.Detail(it) },
        )
        Screen.Camera -> {
            // permissionTick 을 읽어 권한 허용 직후 화면이 다시 그려지도록 함
            val granted = permissionTick >= 0 && context.hasPermission(Manifest.permission.CAMERA)
            if (granted) {
                CameraScreen(
                    repo = repo,
                    onBack = { screen = Screen.Home },
                    onOpenRecord = { screen = Screen.Detail(it) },
                )
            } else {
                Column(
                    Modifier.fillMaxSize().padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("카메라와 위치 권한이 필요합니다.")
                    Button({ launcher.launch(PERMISSIONS) }, Modifier.padding(top = 16.dp)) { Text("권한 허용") }
                }
            }
        }
        is Screen.Detail -> DetailScreen(records, s.id, repo, onBack = { screen = Screen.Home })
    }
}
