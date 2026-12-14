# 포켓루틴 안드로이드 앱 (WebView + 홈 화면 위젯)

웹앱 [포켓루틴](https://jeonghunkim85.github.io/poke-routine/)을 그대로 담은 얇은 안드로이드 껍데기와 홈 화면 위젯입니다.
화면·데이터·Google Drive 동기화는 모두 웹앱이 처리하고, 앱은 다음 세 가지만 더합니다.

1. **전체 화면 WebView** — 폰·10인치 패드 모두 대응(회전해도 다시 로드되지 않음)
2. **홈 화면 위젯** — 배경이 투명한 포켓몬 그림 하나(1×1 ~ 2×2+ 어느 크기로도)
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

1. 릴리스에서 `poke-routine-v1.0.5.apk` 내려받기 — 이미 v1.0.0~v1.0.4가 깔려 있으면 덮어쓰면 됩니다(서명 동일)
2. 파일을 눌러 설치 — 처음이면 "출처를 알 수 없는 앱" 허용이 필요합니다(debug 서명 APK)
3. 홈 화면을 길게 눌러 위젯 → **포켓루틴 상태** 추가 (기본 2×2, 모서리를 끌어 **1×1 한 칸까지 줄이거나 3×2·4×2 로 키울 수 있어요**)
4. 앱을 열어 루틴을 체크하면 위젯 그림이 바로 따라 바뀝니다

## 구조

| 경로 | 역할 |
| --- | --- |
| `MainActivity.kt` | WebView 설정, OAuth 팝업 창, 파일 선택, 다운로드/세이브 저장 |
| `AndroidBridge.kt` | `window.AndroidBridge.updateWidget(json)` · `saveTextFile(name, text)` |
| `WidgetState.kt` | 위젯 상태(JSON) 파싱과 `SharedPreferences` 보관 |
| `SpriteCache.kt` | 그림 캐시 — `filesDir/widget_sprites/sprite.png`(투명 여백 제거) · `sprite.gif`(원본) · GIF 에서 뽑은 프레임 8장(메모리) |
| `WidgetRenderer.kt` | RemoteViews 구성(투명 배경 + ViewFlipper/정지 그림), 런처에 GIF 읽기 권한 부여 |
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
- 움직이는 GIF를 받았으면 프레임 8장을 뽑아 위젯이 번갈아 그린다(아래 참고)
- 알 단계이거나 앱에서 아직 상태를 못 받은 위젯은 기본(알) 아이콘만 보여 줌

## Google 로그인 (v1.0.5 — 팝업이 '잠시만 기다려 주세요'에서 멈추던 문제)

Google Identity Services 는 동의 화면을 `window.open` 팝업으로 띄우고, 끝나면 `window.opener.postMessage` +
`window.close()` 로 부모(웹앱)에 토큰 결과를 넘깁니다. v1.0.4 까지는 팝업 WebView 의 `shouldOverrideUrlLoading` 이
`return !isInAppUrl(url)` 이어서, 허용 목록(호스트 8개)에 없는 호스트로 넘어가면 `true` 를 돌려주고 아무것도 열지 않아
**팝업이 그 화면에서 영원히 멈췄습니다.** v1.0.5 에서 바꾼 것:

- **도메인 전체 허용** — `IN_APP_DOMAIN_SUFFIXES`(`google.com`, `google.co.kr`, `googleapis.com`, `gstatic.com`,
  `googleusercontent.com`, `ggpht.com`, `gvt1.com`, `gvt2.com`, `youtube.com`, `ytimg.com`)의 하위 도메인을 모두 앱 안에서 연다.
  `consent.google.com` · `myaccount.google.com` · `ogs.google.com` · `gds.google.com` · `accounts.google.co.kr` · `lh3.googleusercontent.com` 포함.
- **팝업은 흐름을 끊지 않는다** — 팝업의 `shouldOverrideUrlLoading` 은 http(s)면 어느 호스트든 `false`(팝업 안에서 계속),
  `about:` · `javascript:` · `data:` · `blob:` · `file:` · `content:` 는 WebView 에 맡기고, `intent://` · `market://` · `tel:` 같은
  기기 앱 이동만 `ACTION_VIEW` 로 넘긴다. 외부 브라우저로 보내면 `window.opener` 가 사라져 OAuth 가 완료되지 않는다.
- **팝업 설정·중첩 창** — 팝업 WebView 에도 `allowFileAccess=false` · `allowContentAccess=true` ·
  `mixedContentMode=COMPATIBILITY` · `mediaPlaybackRequiresUserGesture=false` 를 적용하고, `webChromeClient.onCreateWindow` 를
  넣어 팝업 안에서 또 창을 열어도(계정 선택·추가 인증) 같은 방식으로 뜨게 했다. 팝업은 `LinkedHashMap` 으로 스택 관리하고
  `onCloseWindow`(=`window.close()`)는 그 팝업만 닫는다.
- **User-Agent** — `WebSettings.getDefaultUserAgent()` 에서 `; wv`, `Version/4.0 `, ` Build/...` 토큰을 지워 일반 안드로이드
  Chrome 과 같은 UA 로 만든다(`Mozilla/5.0 (Linux; Android 13; SM-X700) … Chrome/119.0.6045.193 Safari/537.36`).
- **안전장치** — 팝업이 우리 앱 주소(`jeonghunkim85.github.io`)로 되돌아오면 스스로 닫을 시간 1.2초를 준 뒤 정리한다.
- 웹앱(`js/sync.js`)의 GIS 호출(`initTokenClient` → `requestAccessToken`)은 팝업 방식 그대로가 맞아 고치지 않았다.

## 위젯 크기 (v1.0.4 — 1×1 부터 2×2·3×2 까지)

`widgetFlipper`·`widgetStaticSprite`는 **`match_parent` × `match_parent`** 라 그림이 위젯 칸을 그대로 채웁니다.
1×1 로 줄이면 한 칸 크기만큼 작게, 2×2·3×2 로 키우면 그만큼 크게 그려집니다.
(`poke_widget_info.xml`: `targetCellWidth/Height=2` 로 기본 2×2, `minWidth/minHeight/minResizeWidth/minResizeHeight=48dp` 로 1×1 까지 축소 허용,
`resizeMode=horizontal|vertical`.)

## 도트 확대 (v1.0.4 — Nearest-Neighbor)

Showdown GIF 원본은 45~140px 짜리 작은 도트 그림입니다. 예전에는 이걸 위젯 크기에 맞춰 `ImageView` 가
bilinear 로 늘려 그려서 도트가 뭉개졌습니다. 이제 `SpriteCache` 가 프레임 8장을 자른 뒤 **Nearest-Neighbor
(`createScaledBitmap(cropped, w, h, filter = false)`) 정수 배(3·2·1배)** 로 미리 키워 넘깁니다.

배율은 8장 합계가 **850KB(ARGB_8888 픽셀당 4바이트)** 를 넘지 않고 최대 변이 **168px** 이하인 가장 큰 정수 배를 고릅니다 —
`RemoteViews` 바인더 한도(약 1MB, `TransactionTooLargeException`)를 넘지 않게 하기 위해서입니다.

| 원본(자른 뒤) | 배율 | 결과 | 8장 합계 |
| --- | --- | --- | --- |
| 피카츄 60×60 | 2배 | 120×120 | 450KB |
| 이상해씨 45×49 | 3배 | 135×147 | 620KB |
| 이브이 64×55 | 2배 | 128×110 | 440KB |
| 리자몽 128×140 | 1배 | 128×140 | 560KB |

원본이 이미 큰 그림(최대 변 84px 초과)은 2배로 키우면 168px·850KB 를 넘어 1배 그대로 넘어갑니다(그림 자체가 커서 괜찮음).

## 움직이는 그림 (v1.0.2 — ViewFlipper 프레임)

`RemoteViews.setImageViewBitmap()`은 정지 비트맵만 넘길 수 있고, GIF 파일을 `content://`로 넘기는 방식(v1.0.1)은
레노버 ZUI 런처에서 첫 프레임만 멈춰 보였습니다. 그래서 **GIF를 미리 프레임으로 잘라** 위젯 안에서 넘기는 방식으로 바꿨습니다.

1. `SpriteCache`가 Showdown GIF(`.../other/showdown/{id}.gif`)를 받아 `android.graphics.Movie`로 디코딩한다
   (GIF89a 프레임 지연·disposal을 Movie가 내부에서 처리하므로 캔버스를 비우고 `setTime(t)` → `draw`만 하면 됨).
2. 애니메이션 길이를 8등분한 시각의 프레임 8장을 뽑는다. `duration()`이 0이면 800ms를 기준으로 삼는다.
3. 8장 **전체의 알파 합집합 바운딩 박스**로 똑같이 잘라(프레임마다 위치가 튀지 않음) Nearest-Neighbor 정수 배로 키운다
   (8장 합계 850KB 이하 · 최대 변 168px 이하 — 위 "도트 확대" 참고).
4. `WidgetRenderer`가 `widgetFrame0~7`에 프레임을 넣고 `widgetFlipper`만 보이게 한다(`flipInterval=180ms`, `autoStart=true`).
5. 프레임을 못 뽑으면(알 단계·GIF 없음) `widgetStaticSprite`에 고해상도 정지 일러스트를 그리고,
   그것도 없으면 알 아이콘을 그린다. 이때는 v1.0.1처럼 GIF를 `content://`로도 한 번 더 시도한다.

`ViewFlipper`는 RemoteViews가 지원하는 뷰지만, **런처가 위젯 안의 뷰 애니메이션을 돌리는지는 런처 구현에 달려 있습니다.**
애니메이션이 막히면 첫 프레임이 그대로 멈춰 보입니다(깨지지 않음).
