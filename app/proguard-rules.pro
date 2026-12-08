# 네이버 지도 SDK
-keep class com.naver.maps.** { *; }
-dontwarn com.naver.maps.**

# CameraX / Camera2 interop
-keep class androidx.camera.camera2.** { *; }
-dontwarn androidx.camera.**

# 앱 코드(작은 크기라 그대로 유지: 리플렉션·JSON 처리 안전)
-keep class com.tripphoto.app.** { *; }

# 오류 위치를 알 수 있게 줄 번호 유지
-keepattributes SourceFile,LineNumberTable
