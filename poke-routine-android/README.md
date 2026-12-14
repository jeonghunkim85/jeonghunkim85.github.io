# 포켓루틴 안드로이드 앱 (WebView + 홈 화면 위젯)

웹앱 [포켓루틴](https://jeonghunkim85.github.io/poke-routine/)을 그대로 담은 얇은 안드로이드 껍데기와 홈 화면 위젯입니다.
화면·데이터·Google Drive 동기화는 모두 웹앱이 처리하고, 앱은 다음 세 가지만 더합니다.

1. **전체 화면 WebView** — 폰·10인치 패드 모두 대응(회전해도 다시 로드되지 않음)
2. **홈 화면 위젯** — 배경이 투명한 포켓몬 그림 하나(2×2 기본, 원하면 늘려서 사용)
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

1. 릴리스에서 `poke-routine-v1.0.1.apk` 내려받기 — 이미 v1.0.0이 깔려 있으면 덮어쓰면 됩니다(서명 동일)
2. 파일을 눌러 설치 — 처음이면 "출처를 알 수 없는 앱" 허용이 필요합니다(debug 서명 APK)
3. 홈 화면을 길게 눌러 위젯 → **포켓루틴 상태** 추가 (기본 2×2, 모서리를 끌어 키울 수 있어요)
4. 앱을 열어 루틴을 체크하면 위젯 그림이 바로 따라 바뀝니다

## 구조

| 경로 | 역할 |
| --- | --- |
| `MainActivity.kt` | WebView 설정, OAuth 팝업 창, 파일 선택, 다운로드/세이브 저장 |
| `AndroidBridge.kt` | `window.AndroidBridge.updateWidget(json)` · `saveTextFile(name, text)` |
| `WidgetState.kt` | 위젯 상태(JSON) 파싱과 `SharedPreferences` 보관 |
| `SpriteCache.kt` | 그림 캐시 — `filesDir/widget_sprites/sprite.png`(투명 여백 제거) · `sprite.gif`(원본) |
| `WidgetRenderer.kt` | RemoteViews 구성(투명 배경 + 포켓몬), 런처에 GIF 읽기 권한 부여 |
| `PokeWidgetProvider.kt` | `AppWidgetProvider` — 앱 갱신 + 1시간 주기 갱신 |

## 웹앱 쪽 연결점

- `js/game.js` `widgetSnapshot(state)` — 화면과 같은 기준으로 이름·단계·XP·진행률·완료 수·코인을 계산
- `js/main.js` `pushWidgetState()` — `window.AndroidBridge`가 있을 때만 JSON을 밀어 넣는다(브라우저에서는 무동작).
  `spriteUrl`(공식 일러스트 PNG) · `animatedSpriteUrl`(Showdown GIF) · 각 폴백 URL을 함께 보낸다
- `js/settings.js` — 세이브 내보내기는 `AndroidBridge.saveTextFile`로 저장(WebView는 `blob:` 다운로드 불가)

## 위젯 갱신 규칙

- 앱에서 체크·상점 사용·날짜 전환 등으로 화면이 갱신될 때마다 즉시 반영
- 시스템 주기 갱신 `updatePeriodMillis` 1시간(최소 허용값 30분보다 길게 잡음)
- 그림은 공식 일러스트 PNG를 먼저 받고, 실패하면 기본 스프라이트 PNG로 넘어감
- 알 단계이거나 앱에서 아직 상태를 못 받은 위젯은 기본(알) 아이콘만 보여 줌

## 움직이는 GIF 테스트

`RemoteViews.setImageViewBitmap()`은 1프레임 비트맵만 넘길 수 있어, GIF 애니메이션은 **파일 자체를 넘기는 방식**으로 시험합니다.

1. `SpriteCache`가 Showdown GIF(`.../other/showdown/{id}.gif`)를 `filesDir/widget_sprites/sprite.gif`로 받는다.
   없으면 예전 흑백 animated GIF로 넘어간다.
2. `FileProvider`(`io.github.jeonghunkim85.pokeroutine.widgetsprites`)로 `content://` URI를 만들고
3. 홈 화면(런처) 패키지들에 `grantUriPermission(..., FLAG_GRANT_READ_URI_PERMISSION)`으로 읽기 권한만 빌려 준 뒤
4. `RemoteViews.setImageViewUri()`로 ImageView에 넘긴다. Android 9(API 28)+의 ImageView는 ImageDecoder로
   GIF를 읽어 `AnimatedImageDrawable`로 그린다.

정지 비트맵을 **먼저** 넣고 URI로 덮어쓰기 때문에, 런처가 RemoteViews 안에서 애니메이션을 재생하지 않는 기기에서는
정지 그림이 그대로 남습니다(깨지지 않음). GIF 애니메이션 재생 여부는 런처 구현에 달려 있어 **태블릿 실기기에서 확인이 필요합니다.**
