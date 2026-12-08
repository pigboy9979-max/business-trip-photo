import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 네이버 지도 키: local.properties 또는 -P 옵션(GitHub Actions 비밀값)에서 읽음
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun key(name: String): String =
    ((project.findProperty(name) as String?) ?: localProps.getProperty(name) ?: System.getenv(name) ?: "").trim()

android {
    namespace = "com.tripphoto.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.tripphoto.app"
        minSdk = 26
        targetSdk = 35
        // GitHub Actions 빌드 번호(build-N)를 버전으로 사용 → 앱 안 업데이트 확인에 씀
        val buildNo = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = buildNo
        versionName = "0.1.$buildNo"

        // 갤럭시(64비트)용 네이티브 라이브러리만 넣음
        ndk { abiFilters += "arm64-v8a" }

        manifestPlaceholders["naverKeyId"] = key("NAVER_CLIENT_ID")
        buildConfigField("String", "NAVER_CLIENT_ID", "\"${key("NAVER_CLIENT_ID")}\"")
        buildConfigField("String", "NAVER_CLIENT_SECRET", "\"${key("NAVER_CLIENT_SECRET")}\"")
    }

    signingConfigs {
        // 저장소에 포함된 고정 키: 새 버전을 설치해도 기존 사진·메모가 유지되도록
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug { signingConfig = signingConfigs.getByName("debug") }
        // 정식 릴리스: 안 쓰는 코드·리소스를 빼서 용량을 줄임. 서명 키는 그대로(기존 앱 위에 업데이트 가능)
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    packaging {
        jniLibs { useLegacyPackaging = true }   // 네이티브 라이브러리를 압축해서 넣음 (내려받는 용량 줄임)
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val camerax = "1.4.2"
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("com.naver.maps:map-sdk:3.24.1")
}
