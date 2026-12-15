# 포켓루틴 안드로이드 앱 (v2.0.0 — 순수 Kotlin 네이티브)

웹앱 [포켓루틴](https://jeonghunkim85.github.io/poke-routine/)과 **같은 세이브 JSON·같은 게임 규칙**을 쓰는
순수 네이티브 안드로이드 앱입니다. v1.0.x 는 웹앱을 WebView 로 담은 껍데기였지만, v2.0.0 은 화면·계산·저장을
모두 Kotlin 으로 다시 구현하고 WebView 를 없앴습니다. 웹앱(`poke-routine/`)은 그대로 남아 있습니다.

- 패키지 `io.github.jeonghunkim85.pokeroutine` · **versionCode 7 / versionName 2.0.0** · minSdk 26 / targetSdk 34
- 서명: `/workspace/.tools/debug.keystore` (SHA-256 `c0e516f4…e826`) — v1.0.0~v1.0.5 와 **같은 인증서**라 덮어쓰기 설치됩니다
- UI: Jetpack Compose (Material 3) · 스프라이트: Coil(ImageDecoder/GIF) · JSON: kotlinx.serialization

## 구조

| 경로 | 역할 |
| --- | --- |
| `MainActivity.kt` | Compose 호스트 — 하단 탭(오늘·기록·도감·설정), 다이얼로그, SAF 파일 내보내기/불러오기 |
| `PokeApp.kt` | 앱 시작 — PokéAPI 캐시 로드, Coil 이 GIF 를 재생하도록 설정 |
| `ui/AppViewModel.kt` | 상태 하나를 들고 날짜 전환 → 진행 정산 → 코인 정산 → 저장 → 위젯 순서를 맞춘다 |
| `ui/TodayScreen.kt` | 포켓몬 스테이지 카드(움직이는 스프라이트·XP 바·말풍선) + 오늘의 체크리스트 |
| `ui/RecordScreen.kt` | 월별 달력(날짜별 달성률·⭐) + 선택 날짜 상세, 부모님 잠금 시 과거 소급 수정 |
| `ui/DexScreen.kt` | 도감 — 세대·이로치·이름/번호 필터, 상세(타입·진화 라인) |
| `ui/SettingsScreen.kt` | 성장 설정·목표 개수·효과음·고정 루틴·세이브·Drive 동기화 상태 |
| `ui/Dialogs.kt` | PIN 패드, 루틴 편집, 오늘만 할 일, 항목 메뉴, 부화·진화·졸업 연출, 불러오기 미리보기 |
| `ui/ShopDialog.kt` | 상점·가방 — 사고, 쓰고, 구매가 100% 되팔기 |
| `data/Models.kt` | 세이브 모델(웹 `store.js` 와 1:1 필드) |
| `data/SaveCodec.kt` | 세이브 JSON 정규화·내보내기·검증(웹 `normalizeState`/`buildExport`/`validateSave` 포팅) |
| `data/SaveStore.kt` | 기기 저장(파일) — 임시 파일에 쓰고 바꿔치기 |
| `data/LegacyMigration.kt` | v1.0.x(WebView)의 localStorage 세이브를 첫 실행 때 한 번 가져오기 |
| `data/Util.kt` | 날짜·시간·요일·숫자 도우미(웹 `util.js`) |
| `game/Game.kt` | XP 계산·성장 단계·도감 등록·소급 지급·날짜 전환 규칙(웹 `game.js`) |
| `game/Shop.kt` | 코인·상점·가방(웹 `shop.js`) |
| `net/PokeApi.kt` | PokéAPI 런타임 로딩 + `filesDir/pokeapi/cache.json` 디스크 캐시, 알 종 뽑기·진화 라인 확정 |
| `drive/GoogleDrive.kt` | Drive appDataFolder OAuth(PKCE)·REST — **아래 ‘Google Drive 동기화’ 참고** |
| `WidgetSync.kt` | 상태가 바뀔 때마다 위젯에 JSON 을 밀고 그림을 다시 받아 그린다 |
| `WidgetState.kt` / `SpriteCache.kt` / `WidgetRenderer.kt` / `PokeWidgetProvider.kt` | 홈 화면 위젯(v1.0.4 기능 그대로) |

## 웹앱(v1.5.1)과의 호환

- **세이브 JSON**: 웹앱이 내보내는 `poke-routine-save-*.json` 과 Drive `appDataFolder` 의 `poke-routine-save.json` 을
  필드 손실 없이 읽고, 웹앱이 다시 읽을 수 있는 모양으로 씁니다. 스키마(version 1)·필드 이름·정규화 규칙이 같습니다.
  PIN(`security`)·동기화 설정(`sync`)은 웹앱처럼 **내보내기에서 빠지고 기기 저장에만** 남습니다.
- **게임 규칙**: 하루 예산 100 XP(여유롭게 40 / 빠르게 200), 항목당 XP = 예산 ÷ 목표 개수, 지각 70%,
  ⭐2배 XP, 하루 XP 상한 없음, 30/60/85/100% 단계, 1 XP = 1 코인, 100% +30 코인 +🍬 사탕 1개,
  가방 되팔기 100% 환불, 진화 단계별 도감 등록, 과거 소급 차분 지급까지 웹앱과 같은 계산을 씁니다.
- **기본 체크리스트**: 아침에 일찍 일어나기(07:50)·수학 1 페이지·영어(라즈) 1권·줄넘기 20회·샤워하기(21:30).
- **이전 버전 기록**: v1.0.x 는 WebView localStorage(`pokeroutine.save.v1`)에 저장했습니다. v2.0.0 을 처음 열 때
  같은 출처의 페이지를 WebView 로 한 번 열어 그 값을 읽어 오고, 없으면 새 세이브로 시작합니다(오프라인이면 다음 실행에 한 번 더 시도).

## 단위 테스트

```
cd poke-routine-android
gradle testDebugUnitTest
```

`app/src/test/java/…/GameRulesTest.kt` (24개) — XP 계산·지각 70%·2배 XP·하루 상한 없음·100% 보너스·코인 중복 방지·
상점 구매/되팔기·사탕/민트/알 사용·도감 단계 등록·기존 세이브 보정·소급·연속 달성일·날짜 전환/이월·위젯 요약.

`app/src/test/java/…/SaveCompatTest.kt` (7개) — **웹앱 엔진(node)이 실제로 만든 세이브 JSON**(`app/src/test/resources/fixtures/`)을
읽어 웹앱이 계산한 XP·코인·진행 이벤트·위젯 값과 같은지 비교하고, 내보낸 JSON 의 필드 집합이 웹앱과 같은지 확인합니다.

## 홈 화면 위젯 (v1.0.4 기능 계승)

- 배경 투명 · 글자 없는 포켓몬 그림 하나, **1×1 한 칸부터 2×2·3×2 까지** 자유롭게(`minWidth/minHeight 48dp`, `resizeMode=horizontal|vertical`)
- Showdown GIF 에서 8프레임 추출 → 알파 합집합으로 잘라 **Nearest-Neighbor 정수 배(3·2·1)** 로 키워
  `ViewFlipper`(180ms)로 넘긴다(8장 합계 850KB 이하 — RemoteViews 바인더 한도 방어)
- 앱에서 부화·진화·체크·아이템 사용·날짜 전환 등 상태가 바뀔 때마다 `WidgetSync.push()` 가 즉시 갱신
- 알 단계이거나 그림이 없으면 투명 배경의 알 그림(`widget_egg.xml`)만 보여 준다

## Google Drive 동기화 — v2.0.0 상태

웹앱은 Google Identity Services(웹 OAuth 클라이언트)로 Drive `appDataFolder` 의 `poke-routine-save.json` 을 백업합니다.
**네이티브 앱은 그 방식을 그대로 쓸 수 없습니다** — 웹 애플리케이션 클라이언트는 토큰 교환에 client secret 을 요구하고,
승인된 리디렉션도 브라우저 원본이기 때문입니다. 네이티브에는 **Android 유형 OAuth 클라이언트**(패키지 이름 + 서명 SHA-1)가 필요합니다.

이 빌드를 만든 환경에서는 Google Cloud Console 화면이 열리지 않아(콘솔 스크립트 로드 차단) 클라이언트를 만들지 못했습니다.
그래서 v2.0.0 에는 **눌러도 되지 않는 동기화 버튼을 두지 않았고**, 설정 화면에 현재 상태와 필요한 단계(SHA-1 포함)를 적어 두었습니다.
`drive/GoogleDrive.kt` 에는 PKCE 인증 URL·코드 교환·파일 찾기/만들기/덮어쓰기/내려받기를 구현해 두었으므로,
콘솔에서 Android 클라이언트를 만든 뒤 `ANDROID_CLIENT_ID` 를 채우고 매니페스트에 그 클라이언트의 리디렉션 스킴을 넣어 다시 빌드하면 바로 동작합니다.

그전까지 기기 사이 이동은 **설정 → 세이브 → 파일로 내보내기 / 파일에서 불러오기**로 합니다.
웹앱이 Drive 에 올린 백업 파일도 그 파일 그대로 불러올 수 있습니다.

## 빌드

JDK 17 + Android SDK 34 + Gradle 8.9 로 빌드합니다(래퍼 jar 는 저장소에 넣지 않았습니다).

```
cd poke-routine-android
gradle assembleDebug \
  -Pandroid.injected.signing.store.file=/workspace/.tools/debug.keystore \
  -Pandroid.injected.signing.store.password=android \
  -Pandroid.injected.signing.key.alias=androiddebugkey \
  -Pandroid.injected.signing.key.password=android
# 결과: app/build/outputs/apk/debug/app-debug.apk
```

서명을 주입하지 않으면 **러너/기본 debug 키**로 서명되어 덮어쓰기 설치가 깨집니다. 위 네 줄을 꼭 함께 넘기세요.
