# 출장사진

갤럭시(안드로이드)용 출장 사진 앱입니다.

- 셔터 한 번에 **근경 + 원경(초광각 자동 전환)** 두 장 촬영
- 촬영 위치(GPS)와 주소를 자동 기록, 사진 파일(EXIF)에도 GPS 저장
- 사진마다 **위치 / 내용** 메모
- 날짜별 **네이버 지도 동선**(번호 마커 + 경로선)과 목록
- 상세 화면: 근경·원경 / 위치도 / 위치·내용 을 한 화면에
- **보고서 PDF**: A4 한 쪽에 한 지점(첫 쪽은 그날 전체 동선 지도 + 목록). 휴대폰 `다운로드/출장사진` 폴더에 저장되고, 카카오톡·메일·Quick Share로 바로 보낼 수 있음 → 회사 PC에서 열어서 출력

## 설치 (휴대폰)

1. 이 저장소의 **Releases**에서 가장 최근 `출장사진.apk`를 휴대폰으로 내려받습니다.
2. 파일을 열고, "출처를 알 수 없는 앱 설치"를 허용하면 설치됩니다.
3. 새 버전도 같은 방법으로 덮어 설치하면 기존 사진·메모는 그대로 남습니다.

## 네이버 지도 키 설정

1. [네이버 클라우드 플랫폼](https://console.ncloud.com) → Maps → Application 등록
   - 사용 API: **Dynamic Map**(앱 지도), **Static Map**(PDF 위치도)
   - Android 앱 패키지 이름: `com.tripphoto.app`
2. 발급된 Client ID / Client Secret을 GitHub 저장소 **Settings → Secrets and variables → Actions**에 등록
   - `NAVER_CLIENT_ID`, `NAVER_CLIENT_SECRET`
3. Actions 탭에서 "APK 빌드"를 다시 실행하면 지도가 나오는 APK가 만들어집니다.

키가 없어도 촬영·메모·PDF는 동작합니다(지도 자리에 좌표만 표시).

## 개발

Android Studio에서 열거나, `local.properties`에 `NAVER_CLIENT_ID=...`, `NAVER_CLIENT_SECRET=...`를 넣고 `./gradlew assembleDebug`.
