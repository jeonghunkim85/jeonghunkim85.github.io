# 포켓루틴 안드로이드 앱 (WebView + 홈 화면 위젯)

웹앱 [포켓루틴](https://jeonghunkim85.github.io/poke-routine/)을 그대로 담은 얇은 안드로이드 껍데기와 홈 화면 위젯입니다.
화면·데이터·Google Drive 동기화는 모두 웹앱이 처리하고, 앱은 다음 세 가지만 더합니다.

1. **전체 화면 WebView** — 폰·10인치 패드 모두 대응(회전해도 다시 로드되지 않음)
2. **홈 화면 위젯** — 지금 키우는 포켓몬 그림·이름·단계·XP 진행률·오늘 루틴 완료 수·코인
3. **네이티브 보조** — Google OAuth 팝업, 세이브 파일 선택/저장, 일반 다운로드

## 빌드

Android SDK 없이 GitHub Actions에서 빌드합니다(`.github/workflows/android-apk.yml`).
`poke-routine-android/` 아래가 바뀌면 자동으로 실행되고, 결과는 두 곳에 남습니다.

- Actions 아티팩트: `poke-routine-debug-apk`
- 릴리스: `android-v1.0.0` 태그의 `poke-routine-v1.0.0.apk`

로컬에서 빌드하려면 JDK 17과 Gradle 8.9가 필요합니다(래퍼 jar는 저장소에 넣지 않았습니다).

```
cd poke-routine-android
gradle assembleDebug
# 결과: app/build/outputs/apk/debug/app-debug.apk
```

## 설치

1. 릴리스에서 `poke-routine-v1.0.0.apk` 내려받기
2. 파일을 눌러 설치 — 처음이면 "출처를 알 수 없는 앱" 허용이 필요합니다(debug 서명 APK)
3. 홈 화면을 길게 눌러 위젯 → **포켓루틴 상태** 추가
4. 앱을 열어 루틴을 체크하면 위젯이 바로 따라 바뀝니다

## 구조

| 경로 | 역할 |
| --- | --- |
| `MainActivity.kt` | WebView 설정, OAuth 팝업 창, 파일 선택, 다운로드/세이브 저장 |
| `AndroidBridge.kt` | `window.AndroidBridge.updateWidget(json)` · `saveTextFile(name, text)` |
| `WidgetState.kt` | 위젯 상태(JSON) 파싱과 `SharedPreferences` 보관 |
| `SpriteCache.kt` | 포켓몬 그림을 내려받아 `filesDir/widget_sprite.png`로 캐시 |
| `WidgetRenderer.kt` | RemoteViews 구성(이름·단계·진행률·오늘 완료·코인) |
| `PokeWidgetProvider.kt` | `AppWidgetProvider` — 앱 갱신 + 1시간 주기 갱신 |

## 웹앱 쪽 연결점

- `js/game.js` `widgetSnapshot(state)` — 화면과 같은 기준으로 이름·단계·XP·진행률·완료 수·코인을 계산
- `js/main.js` `pushWidgetState()` — `window.AndroidBridge`가 있을 때만 JSON을 밀어 넣는다(브라우저에서는 무동작)
- `js/settings.js` — 세이브 내보내기는 `AndroidBridge.saveTextFile`로 저장(WebView는 `blob:` 다운로드 불가)

## 위젯 갱신 규칙

- 앱에서 체크·상점 사용·날짜 전환 등으로 화면이 갱신될 때마다 즉시 반영
- 시스템 주기 갱신 `updatePeriodMillis` 1시간(최소 허용값 30분보다 길게 잡음)
- 그림은 공식 일러스트 PNG를 먼저 받고, 실패하면 기본 스프라이트 PNG로 넘어감(위젯은 정지 이미지만 표시)
- 앱에서 아직 상태를 못 받은 위젯은 "포켓루틴을 열어 시작해 주세요" 안내만 보여 줌
