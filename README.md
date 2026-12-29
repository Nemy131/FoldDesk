# FoldDesk

갤럭시 Z 폴드7과 갤럭시 탭 S8 울트라에서 Windows PC를 원격으로 쓰는 안드로이드 앱입니다. PC에는 [Sunshine](https://github.com/LizardByte/Sunshine)이 필요합니다.

- 받기: [최신 버전](https://github.com/Nemy131/FoldDesk/releases/latest)의 `FoldDesk-X.Y.Z.apk`
- 필요한 기기: 안드로이드 11 이상
- 0.4.0부터는 앱이 새 버전을 확인합니다. 설치는 직접 눌러야 시작합니다.

## 기능

- 접은 화면, 펼친 화면, 태블릿에 맞춘 화면 배치
- 두 손가락으로 확대·축소, 트랙패드, S펜
- 한글 입력, 자주 쓰는 단축키 도구
- 접고 펴거나 연결이 끊겼을 때 다시 연결

## 빌드

1. JDK 17, Android SDK, NDK를 설치합니다.
2. `git submodule update --init --recursive`
3. `./gradlew :app:assembleNonRootDebug`

## 출처와 라이선스

[Moonlight for Android](https://github.com/moonlight-stream/moonlight-android)를 고쳐 만들었습니다. Moonlight 팀이 만들거나 보증하는 앱이 아닙니다. 고친 내용은 2026년 12월부터의 커밋 기록에 있습니다.

GPL-3.0으로 배포합니다. 전문은 [LICENSE.txt](LICENSE.txt)에 있습니다.
