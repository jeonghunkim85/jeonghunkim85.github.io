# 포켓루틴 안드로이드 앱 (v2.1.5 — 🎰 이로치 천장(Pity) · 상점 부적 카드 진행도)

웹앱 [포켓루틴](https://jeonghunkim85.github.io/poke-routine/)과 **같은 세이브 JSON·같은 게임 규칙**을 쓰는
순수 네이티브 안드로이드 앱입니다. v1.0.x 는 웹앱을 WebView 로 담은 껍데기였지만, v2.0.0 은 화면·계산·저장을
모두 Kotlin 으로 다시 구현하고 WebView 를 없앴습니다. 웹앱(`poke-routine/`)은 그대로 남아 있습니다.

- 패키지 `io.github.jeonghunkim85.pokeroutine` · **versionCode 26 / versionName 2.1.5** · minSdk 26 / targetSdk 34
- 서명: `/workspace/.tools/debug.keystore` (SHA-256 `c0e516f4…e826`) — v1.0.0~v1.0.5 와 **같은 인증서**라 덮어쓰기 설치됩니다
- UI: Jetpack Compose (Material 3) · 스프라이트: Coil(ImageDecoder/GIF) · JSON: kotlinx.serialization

## 구조

| 경로 | 역할 |
| --- | --- |
| `MainActivity.kt` | Compose 호스트 — 폰은 하단 탭, 태블릿은 좌측 레일(오늘·월별·기록·도감·⚔️배틀·설정), 다이얼로그, SAF 파일 내보내기/불러오기 |
| `PokeApp.kt` | 앱 시작 — PokéAPI 캐시·배틀 번들(assets/battle-data.json) 로드, Coil 이 GIF 를 재생하도록 설정 |
| `ui/AppViewModel.kt` | 상태 하나를 들고 날짜 전환 → 진행 정산 → 코인 정산 → 저장 → 위젯 순서를 맞춘다. ⚔️ 배틀 세션·연출·정산도 여기서. 알림은 `toasts` 큐(v2.1.4)로 차례대로 |
| `ui/ToastQueue.kt` | 토스트(스낵바) 알림 큐(`PokeToast`·`ToastQueue`) — 한 번에 여러 알림이 겹쳐도 덮여 사라지지 않게 순서를 지킨다 (순수 Kotlin) |
| `ui/TodayScreen.kt` | 포켓몬 스테이지 카드(움직이는 스프라이트·XP 바·말풍선) + 오늘의 체크리스트 |
| `ui/RecordScreen.kt` | 월별 달력(날짜별 달성률·⭐) + 선택 날짜 상세, 부모님 잠금 시 과거 소급 수정 |
| `ui/HistoryScreen.kt` | 📜 활동 기록 — 코인·XP 변동(coin_xp)·아이템·포켓몬·배틀을 날짜별로, `전체 / 코인·XP / 포켓몬 / 아이템 / 배틀` 필터 칩과 증감 뱃지(부모님 잠금 없이) |
| `ui/DexScreen.kt` | 도감 — 세대·이로치·이름/번호 필터, 상세(타입·진화 라인) |
| `ui/BattleScreen.kt` | ⚔️ 배틀 — 로비(난이도·6슬롯 파티·추천 자동 편성·도감 그리드·상성 힌트) · 배틀(기술 4버튼·교체·배속) · 결과(코인·배지·생존) |
| `ui/SettingsScreen.kt` | 화면 모드(네이티브/웹뷰)·성장 설정·⚔️ 배틀 설정·목표 개수·효과음·고정 루틴·세이브·Drive 동기화 상태 |
| `ui/TabletLayout.kt` | 태블릿 분기 규칙(폰 < 600dp 그대로, ≥ 600dp 레일, ≥ 900dp 2·3단) — 순수 함수 |
| `ui/TabletRail.kt` | 태블릿 좌측 `NavigationRail` + 몬스터볼 표식(코인·사탕·부모님 잠금·저장 시각) |
| `ui/WeekStats.kt` | '이번 주 달성률' 카드 값(월~일 7칸·평균·⭐) — 순수 함수 |
| `ui/WebModeScreen.kt` | 웹뷰 모드 — 웹앱 전체 화면 + 뷰포트·글자 배율 고정 + `AndroidScreenBridge` + 세이브 주입/회수 |
| `web/ScreenBridge.kt` | 웹앱 설정의 `📱 네이티브 모드로 전환` 버튼이 부르는 다리(`@JavascriptInterface`) — 단위 테스트 가능 |
| `web/WebSaveBridge.kt` | 웹뷰 ↔ 네이티브 세이브 다리(주입 스크립트·결과 해석·덮어쓰기 판단) — 순수 함수 |
| `ui/PokeTab.kt` / `ui/ScreenMode.kt` | 탭 정의(폰 라벨·레일 짧은 이름) / 화면 모드 저장(SharedPreferences) |
| `ui/Dialogs.kt` | PIN 패드, 루틴 편집, 오늘만 할 일, 항목 메뉴, 부화·진화·졸업 연출, 불러오기 미리보기 |
| `ui/ShopDialog.kt` | 상점·가방 — 사고, 쓰고, 구매가 100% 되팔기 |
| `data/Models.kt` | 세이브 모델(웹 `store.js` 와 1:1 필드) — v2 `settings.battle`·`battle` 블록 포함 |
| `data/SaveCodec.kt` | 세이브 JSON 정규화·내보내기·검증(웹 `normalizeState`/`buildExport`/`validateSave` 포팅) |
| `data/BattleSchema.kt` | ⚔️ 배틀 설정·배틀 블록 기본값·범위 보정(웹 `makeBattleSettings`/`makeBattleState` 의 순수 규칙) |
| `data/SaveStore.kt` | 기기 저장(파일) — 임시 파일에 쓰고 바꿔치기 |
| `data/LegacyMigration.kt` | v1.0.x(WebView)의 localStorage 세이브를 첫 실행 때 한 번 가져오기 |
| `data/Util.kt` | 날짜·시간·요일·숫자 도우미(웹 `util.js`) |
| `game/Game.kt` | XP 계산·성장 단계·도감 등록·소급 지급·날짜 전환 규칙(웹 `game.js`) |
| `game/Shop.kt` | 코인·상점·가방(웹 `shop.js`) |
| `game/History.kt` | 활동 기록 쌓기·보관 규칙·날짜 묶음·필터(웹 `history.js`) — `battle`·`coin_xp` 기록 종류 포함, 보관 상한 500 |
| `game/BattleData.kt` | ⚔️ 배틀 번들(`assets/battle-data.json`) 로더 — 기술 938종·18타입 상성표·관장 4인·챔피언·연습 팀·폴백 기술 |
| `game/Battle.kt` | ⚔️ 배틀 엔진(웹 `battle.js` 포팅) — 50레벨 스탯·상성·데미지·랭크·상태이상·AI·도전권·보상·추천 편성·정산 |
| `net/PokeApi.kt` | PokéAPI 런타임 로딩 + `filesDir/pokeapi/cache.json` 디스크 캐시, 알 종 뽑기·진화 라인 확정 |
| `drive/DriveAuth.kt` | Google 계정 승인 — Google 권장 Android 방식(`AuthorizationClient`, play-services-auth) |
| `drive/DriveSync.kt` | Drive 실행부 — 찾기/만들기/덮어쓰기/내려받기, 토큰 보관(메모리), 401 재시도 |
| `drive/DriveSyncLogic.kt` | 동기화 판단(웹 `planSync` 이식)·내용 해시·상태 문구 — 순수 함수 |
| `drive/GoogleDrive.kt` | Drive REST(appDataFolder) — **아래 ‘Google Drive 동기화’ 참고** |
| `WidgetSync.kt` | 상태가 바뀔 때마다 위젯에 JSON 을 밀고 그림을 다시 받아 그린다 |
| `WidgetState.kt` / `SpriteCache.kt` / `WidgetRenderer.kt` / `PokeWidgetProvider.kt` | 홈 화면 위젯(v1.0.4 기능 그대로) |

## 웹앱(v1.6.5)과의 호환

- **세이브 JSON**: 웹앱이 내보내는 `poke-routine-save-*.json` 과 Drive `appDataFolder` 의 `poke-routine-save.json` 을
  필드 손실 없이 읽고, 웹앱이 다시 읽을 수 있는 모양으로 씁니다. 스키마 **v2**·필드 이름·정규화 규칙이 같습니다.
  v1 세이브는 불러올 때 `settings.battle`(켜짐·목표 달성 시·2장·40🪙·연습 OFF)과 빈 `battle` 블록을 채워 v2로 올립니다.
  `battle` 블록 = `date`·`usedToday`·`coinsToday`·`winsToday`·`lossesToday`·`badges`·`trophy`·`party`·`moveCache`·`recent`(최대 20).
  웹앱·안드로이드·Drive·웹뷰 모드가 같은 `battle` 블록을 주고받으며, 배지·트로피·전적·파티·기술 캐시가 양쪽에서 그대로 보입니다.
  이로치 천장 `shinyPity`(정수, 없던 세이브는 0)도 양쪽이 같은 이름·정규화 규칙(`max(0, floor(Number(v) || 0))`)으로 주고받습니다.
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
읽어 웹앱이 계산한 XP·코인·진행 이벤트·위젯 값과 같은지 비교하고, 내보낸 JSON 의 필드 집합(활동 기록 포함)이 웹앱과 같은지 확인합니다.

`app/src/test/java/…/DriveSyncTest.kt` (16개) — Drive 동기화 판단이 웹 `js/sync.js` 와 같은지(없음→올리기·Drive 최신→내리기·
이 기기 최신→올리기·양쪽 변경→충돌·1초 여유·첫 동기화 충돌), 내용 해시(djb2) 동일성, 시각·상태 문구 표시,
multipart 업로드 본문 모양, 동기화 파일 이름, 등록된 Android 클라이언트 ID·리디렉션 스킴 규칙.

`app/src/test/java/…/RarityTest.kt` (7개) — **등급 판별이 웹앱 `getSpeciesRarity` 와 같은지**(환상>전설 우선순위, 포획률 경계
45·46·120·121, 종 정보 없음→일반, `legendary` 호환 속성)와 **등급 필드가 없는 예전 디스크 캐시를 캐시 미스로 보는지**(`isRarityComplete`).
`app/src/test/java/…/OwnedPriorityTest.kt` (10개) — **도감 미보유 우선**이 웹앱과 같은지(아래 참고).
`app/src/test/java/…/TabletLayoutTest.kt` (9개) — 태블릿 분기 경계(599/600·899/900), 폰 폭에서 절대 켜지지 않음,
레일 폭 96/88, 스테이지 열 452dp 상한, 도감 5~6열, 폰을 가로로 돌려도 폰 화면 유지(가장 좁은 폭 분기).

`app/src/test/java/…/WeekStatsTest.kt` (5개) — 주는 월~일 7칸, 오늘·앞날 구분, 기록 있는 날만 평균, ⭐ 수, 빈 주 표시.

`app/src/test/java/…/WebSaveBridgeTest.kt` (12개) — 주입 스크립트가 세이브를 글자 그대로 옮기는지, `evaluateJavascript`
결과(JSON 문자열) 해석, 빈 값·깨진 JSON·**빈 새 세이브는 덮어쓰지 않음**, 저장 시각만 다르면 건너뜀, PIN·Drive 설정은
기기 것 유지, **네이티브 → 웹뷰 → 네이티브 왕복에서 코인·도감·오늘 루틴이 그대로**.

**모두 합쳐 231개입니다** (`ShinyPityTest.kt` 18개 = 이로치 천장 정규화·기본/소프트/하드 확률 경계(부적 12회·미보유 40회)·`shinyPityInfo`·상점 한 줄 문구·적용 순간 1회(+1/0 리셋)·중복 적용 방지·부적 구매/되팔기 엣지·확률 1 이면 `resolveLine` 이 항상 이로치, `BattleTest.kt` 38개 = 번들 938종·상성표 324칸·스탯/성격/등급·데미지·랭크·순서·교체·기절·반짝 수호·변화기·무승부·AI·기술 선별 골든·후보 풀 추출·PokéAPI 응답 파싱·핸디캡·SP 비용/흐름/폴백/AI SP·난이도 상향·도전권 goal/check·보상/배지/트로피/상한·연습·추천 편성·세이브 v1→v2·v2 왕복·웹앱 배틀 픽스처·12시드 완주), `DexMilestoneTest.kt` 14개 = 도감 마일스톤 지급·기준점·단위 변경·이어치기·중복 방지·웹 필드 호환과 인스턴트 할 일 2배 XP·v2.1.4 마일스톤 알림 문구·알림 큐, `MilestoneNoticeTest.kt` 4개 = 마일스톤 알림 시각·색·표시 시간(LONG)·큐 사용·refresh announce 무관 알림·MainActivity 순차 표시와 이벤트 창 대기, `ScreenBridgeTest.kt` 3개 = JS 이름·메서드 이름·세이브 먼저 읽고 복귀, `HistoryTest.kt` 22개 = 기록 수집·보존·세이브 호환과 코 `ScreenBridgeTest.kt` 3개 = JS 이름·메서드 이름·세이브 먼저 읽고 복귀, `HistoryTest.kt` 22개 = 기록 수집·보존·세이브 호환과 코인·XP 이력(체크·지각·해제·소급·정산·필터), `DexFilterTest.kt` 4개 = 도감 등급 필터,
`RoutineEditTest.kt` 18개 = 고정 루틴 편집 상태 전이, `ScrollNestingTest.kt` 1개 = 스크롤 중첩 정적 점검,
`JumpAnimationTest.kt` 3개 = 포켓몬 탭 점프 궤도, `WebViewCacheTest.kt` 12개 = 웹뷰 캐시 비우기·LOAD_NO_CACHE·loadUrl 순서·서비스 워커 해제·캐시 저장소 삭제·삭제를 await 한 뒤 새로고침·웹뷰 MATCH_PARENT·`?t=` 주소·about:blank 제외).
`UiVisibilityTest.kt` 4개 = 토스트 명시적 고대비 색(`PokeSnackbarHost`·`#1E2430`/`#FFFFFF`·기본 SnackbarHost 미사용)·부모님 잠금 전 부모님 전용 설정 숨김(`showParentSettings`·잠금 해제 블록 안에서만 성장·배틀·루틴·Drive·세이브)·잠금 만료 재판단·연습 모드 OFF 시 로비에서 연습 카드/안내 미렌더링.

## 🎰 이로치 천장(Pity) — v2.1.5 (웹앱 v1.6.5와 같은 규칙)

- **세이브 필드 `shinyPity`**: 마지막 이로치 이후 연속으로 일반 알이 나온 횟수(정수, 기본 `0`, `SCHEMA_VERSION 2` 유지). 없던 구버전 세이브는 0으로 열리고, 음수·소수·문자열은 웹앱과 같은 `max(0, floor(Number(v) || 0))` 로 정리합니다. 내보내기·기기 저장·Drive 동기화·웹뷰 모드까지 같은 이름으로 주고받습니다(`Models.kt` `SaveState.shinyPity` · `SaveCodec.kt`).
- **확률 곡선(소프트 천장 + 하드 천장)** — `Game.shinyRateOf(state)` · `Game.shinyPityInfo(state)` (웹 `js/game.js` `SHINY_PITY_CHARM`/`SHINY_PITY_NORMAL` 과 같은 상수):
  - **빛나는 부적 보유**: 1~8회 `12.5%` → 9회 `22.5%` → 10회 `32.5%` → 11회 `42.5%` → **12회 100% 확정**(`base 1/8`, `softStart 9`, `step +0.10`, `hardCap 12`).
  - **부적 미보유**: 1~24회 `3.125%` → 25회부터 `+4%p`씩 → **40회 100% 확정**(`base 1/32`, `softStart 25`, `step +0.04`, `hardCap 40`).
  - `roll = max(0, shinyPity) + 1`. `roll >= hardCap` 이면 `1.0` 이고 `PokeApi.resolveLine` 은 `random.nextDouble() < shinyRate` 라 확률 1이면 항상 이로치입니다.
- **갱신 시점(이중 카운트 방지)**: 네트워크 요청 전후가 아니라 `AppViewModel.resolveEgg` 의 `target != null && target.speciesId == null` 가드 안에서 `Game.applyEggSpecies(target, line, state)` 가 **실제로 적용되는 순간에만** 한 번 갱신합니다 — 이로치면 `shinyPity = 0`, 일반이면 `+1`. 이미 종이 정해진 개체에 다시 적용해도(재시도·중복 호출) 세지 않습니다(`Game.applyEggSpecies` 의 `firstApply` 가드).
- **상점 표시**: 상점의 빛나는 부적 카드에 `Shop.shinyPityLine(state)` 한 줄을 보여 줍니다 — 보유 시 `보유 중 · 천장 3 / 12 · 다음 알 12.5%`, 하드 천장 직전이면 `보유 중 · 천장 11 / 12 · 다음 알 100% 확정!`, 미보유 시 가방 섹션에 `아직 없어요 · 천장 3 / 40 · 다음 알 3.1%`. 부적 구매·되팔기는 `shinyPity` 를 건드리지 않고 곡선만 바꿉니다(미보유로 20회 쌓은 뒤 부적을 사면 다음 알이 확정 이로치).
- **검증**: 안드로이드 단위 테스트 **231개 전부 통과**(기존 213 + `ShinyPityTest` 18). APK versionCode 26 / versionName 2.1.5, 기존과 같은 서명(SHA-1 `A6:2C:EB:5D:83:E6:4C:99:08:9B:12:C4:CF:40:F3:54:0F:72:E9:26`).

## v2.1.4 — 도감 마일스톤 코인 지급 알림 · 알림 큐 (웹앱 v1.6.4와 같은 규칙)

- **도감 마일스톤 코인 지급 알림**: 도감이 단위(기본 10마리)를 넘어 보너스 코인이 지급되면 **금색 토스트**(`PokeToast.KIND_MILESTONE` — 배경 `#FBBF24` · 글자 `#3F1D00` · 16sp Bold · `SnackbarDuration.Long` 10초)로 `🎉 도감 10마리 달성! +200 🪙` 를 띄웁니다. 문구는 `Shop.dexMilestoneMessages`(웹 `js/shop.js` 와 같은 규칙)로 **도달한 단위마다 한 줄씩** 만듭니다(여러 단위를 건너뛰어도 `.last()` 하나만 보여 주지 않음).
- **원인과 수정**:
  - 예전에는 `AppViewModel.message` 상태 하나뿐이라 `refresh()` 가 “🎓 도감 등록” → “🎉 오늘 목표 달성” → “🎉 도감 마일스톤”을 연달아 `say` 하면 마지막 하나만 남았고, **이상한 사탕(`useItem`)·과거 소급(`finishRetro`)·항목 추가**처럼 `refresh()` 뒤에 자기 메시지를 `say` 하는 경로에서는 마일스톤 메시지가 통째로 덮여 사라졌습니다. 이제 모든 알림이 **`toasts` 큐**(`ui/ToastQueue.kt`)에 도착 순서대로 쌓이고 `MainActivity` 가 `showSnackbar(PokeToastVisuals.of(item))` 로 하나씩 꺼내 보여 준 뒤 `consumeMessage(item.id)` 합니다.
  - 같은 `refresh()` 가 띄우는 부화·진화·졸업 **`EventDialog`(AlertDialog — 별도 창이라 스낵바를 가림)** 가 떠 있는 동안에는 알림을 보류했다가(`while (vm.eventQueue.isNotEmpty()) delay(120)`), 창을 닫으면 이어서 보여 줍니다.
  - `refresh(announce = false)` 경로(성장 설정 변경·세이브 불러오기·Drive 복원·웹뷰 세이브 적용 등)와 `retryLegacyIfNeeded` 에서도 `sayMilestones(dexBonus)` 로 **코인이 실제로 지급된 순간이면 항상** 알립니다(기준만 다시 잡는 `rebaseDexMilestone` 은 제외).
- **검증**: 안드로이드 단위 테스트 **213개 전부 통과**(기존 207 + `DexMilestoneTest` 2 = 문구·큐, `MilestoneNoticeTest` 4 = 시각·색·큐·refresh·MainActivity). APK versionCode 25 / versionName 2.1.4, 기존과 같은 서명(SHA-1 `A6:2C:EB:5D:83:E6:4C:99:08:9B:12:C4:CF:40:F3:54:0F:72:E9:26`).

## v2.1.3 — 토스트 가독성 · 부모님 잠금 설정 숨김 · 연습 모드 완전 숨김 (웹앱 v1.6.3과 같은 규칙)

- **토스트(스낵바) 글자 가독성**: Material3 기본 스낵바는 배경·글자를 테마의 `inverseSurface`/`inverseOnSurface` 반전에 맡기는데, `PokeTheme` 의 Typography 가 `bodyMedium` 등에 어두운 글자색(`PokeColors.ink` = `#2B2B33`)을 박아 둬서 어두운 스낵바 배경 위에서 글자가 묻혀 보였습니다(라이트·다크 모드 모두). `ui/Components.kt` 에 **`PokeSnackbarHost`** 를 추가해 테마 색 반전에 기대지 않고 명시적 고대비 색으로 그립니다 — 어두운 캡슐 배경 `#1E2430`(`PokeColors.toastBg`) + 순백 글자 `#FFFFFF`(`PokeColors.toastText`) + 옅은 테두리(`toastBorder`) + 그림자(`shadowElevation = 8.dp`). 폰 `Scaffold` 와 태블릿 셸 두 곳 모두 기본 `SnackbarHost` 대신 이 호스트를 씁니다(`MainActivity.kt`).
- **부모님 잠금 해제 전 설정 항목 숨김**: 웹앱은 `.view-settings.is-locked .parent-only { display:none !important }` 로 잠금 상태에서 부모님 전용 블록(성장·고정 루틴·배틀·Drive·세이브)을 숨기고 잠금 카드·화면 모드 전환·정보만 보여 줍니다. 네이티브 `ui/SettingsScreen.kt` 도 같은 규칙으로 **`showParentSettings(unlocked)`** (`internal fun`, 잠금이 풀렸을 때만 true) 블록 안에서만 성장·배틀·고정 루틴·Drive 동기화·세이브 카드를 그립니다. 잠금 상태에서는 **부모님 잠금 카드 + 화면 모드(네이티브/웹뷰 전환) + 정보(버전·GitHub Releases 링크)** 만 보입니다. 잠금은 10분 뒤 저절로 풀리므로 `LaunchedEffect(unlocked)` 로 5초마다 다시 판단해 화면을 켜 둔 채로도 부모님 설정이 사라집니다.
- **연습 모드 OFF 시 배틀 로비에서 완전히 숨김**: `ui/BattleScreen.kt` 의 `BattleLobby` 에서 `if (sb.practice)` 일 때만 연습 모드 카드를 그리고, 꺼져 있을 때 보이던 「🎈 연습 모드 — OFF」 안내 카드·부모님 설정 경로 안내를 **삭제**했습니다. 아이가 배틀 메뉴에 들어가도 연습 모드라는 기능이 있다는 사실 자체를 알 수 없습니다(웹앱 `js/battle-ui.js` 도 같은 규칙으로 `practiceCard = sb.practice ? tierCard(...) : ''`).
- **검증**: 안드로이드 단위 테스트 **207개 전부 통과**(기존 203 + `UiVisibilityTest` 4). APK versionCode 24 / versionName 2.1.3, 기존과 같은 서명(SHA-1 `A6:2C:EB:5D:83:E6:4C:99:08:9B:12:C4:CF:40:F3:54:0F:72:E9:26`).

## 📜 기록보기 코인·XP 이력 — v2.1.2 (웹앱 v1.6.2와 같은 규칙)

- **새 기록 종류 `coin_xp`(코인·XP)**: 코인이나 경험치가 늘거나 줄 때마다 한 줄이 남습니다(웹 `js/history.js` 와 같은 kind·필드·정리 규칙, `SCHEMA_VERSION 2` 유지).
  - **루틴 체크·지각 체크** — 루틴 이름으로 `+20 XP · +20 🪙` 처럼 한 줄에 함께 남습니다(1 XP = 1 코인을 체크하는 순간 바로 지급하고 `log.coinsGranted` 에 기록). 지각은 70%(예: `지각 완료 · +14 XP · +14 🪙`).
  - **체크 해제** — 줄어든 XP를 음수로 남깁니다(`체크 해제 · −20 XP`). 이미 준 코인은 회수하지 않으므로 코인 증감은 표시하지 않습니다. 다시 체크하면 XP만 돌아오고(`+20 XP`) 코인은 중복 지급하지 않습니다.
  - **과거 소급(부모님 전용)** — 실제로 지급된 XP가 `과거 기록 소급 · 12월 10일 (목) · +100 XP` 처럼 남습니다(루틴 이름 또는 `과거 기록 전체 완료`). 되돌려도 이미 준 XP는 회수하지 않습니다.
  - **루틴 밖의 정산** — 성장 설정 변경·항목 추가/삭제처럼 바깥 변화로 오늘 XP가 늘면 `오늘 루틴 XP 정산` 줄이 남습니다.
  - **그 밖의 코인·XP 변동** — 상점 구매(`−120 🪙`), 되팔기(`+60 🪙`), 이상한 사탕(`+25 XP`), 하루 목표 100% 보너스(`+30 🪙`), 도감 마일스톤 보너스(`+200 🪙`), 배틀 보상(`+15 🪙`)도 모두 증감 뱃지로 보입니다.
- **기록 화면**: 필터 칩 `전체 / 코인·XP / 포켓몬 / 아이템 / 배틀`(건수 표시) — `코인·XP` 는 coin_xp 줄과 코인·XP가 움직인 모든 줄(상점·사탕·배틀 보상·보너스 포함)을 모읍니다. 각 줄에 증감 뱃지(`+20 XP` 파랑 · `−20 XP` 회색 · `+20 🪙` 금색 · `−120 🪙` 빨강)가 붙습니다.
- **보관 상한**: 루틴 체크마다 줄이 쌓여도 최근 기록이 금방 밀리지 않게 `HISTORY_MAX` 를 200 → **500** 으로 넓혔습니다(최근 3일은 상한과 무관하게 보존, 최근 7일 표시).
- **검증**: 안드로이드 단위 테스트 **203개 전부 통과**(기존 196 + HistoryTest 코인·XP 이력 7). APK versionCode 23 / versionName 2.1.2, 기존과 같은 서명(SHA-1 `A6:2C:EB:5D:83:E6:4C:99:08:9B:12:C4:CF:40:F3:54:0F:72:E9:26`).

## 🔋 SP(기력) 시스템·난이도 상향 — v2.1.1 (웹앱 v1.6.1과 같은 규칙)

- **SP(기력)**: 플레이어·AI 각각 팀 단위 풀 — 시작 `3` · 최대 `10` · 매 턴 끝 `+2` 회복(교체한 턴에도, 전투가 끝난 턴은 제외). 전투 세션 안에서만 쓰는 값이라 세이브 v2 스키마는 그대로입니다.
- **기술 비용**: 회복기(`heal > 0`, `drain` 아님) `3 SP` · 그 외 변화·버프기 `2 SP` · 공격기 위력 `≤50` → `0 SP` / `51~80` → `2 SP` / `81~105` → `3 SP` / `≥106` → `4 SP`. 웹 `battle.js` 의 `moveSpCost` 와 같습니다.
- **배틀 화면**: 내 쪽 `⚡ SP 3/10 · 턴당 +2` / 상대 쪽 `⚡ 상대 SP 3/10` 칩과 10칸 SP 게이지, 기술 버튼의 `무료(0 SP)` / `⚡ N SP` 뱃지, SP 부족 시 비활성 + `SP 부족` 표기, 4개 기술을 모두 못 쓰면 `⚔ 기본 공격(몸통박치기 · 무료 0 SP)` 버튼(`index = -1`, PP·SP 무소모)과 안내 문구를 보여 줍니다.
- **AI**: 같은 팀 SP 풀을 쓰며 지금 SP로 쓸 수 있는 기술(PP 남음 + 비용 ≤ SP)만 고릅니다. 쓸 수 있는 기술이 없으면 기본 공격으로 넘어가고, 연습 모드 기술 예고도 이 안에서 고릅니다.
- **난이도 상향**: 상대 파워 맞춤 `handicapScale` 을 `0.80~1.00` 에서 **`1.00~1.15`** 로 — 내 파티가 약해도 상대는 제 실력(1.00) 그대로, 내 파티가 강하면 상대가 최대 1.15배까지 올라갑니다. AI 최선 수 선택 확률 관장전 `0.70 → 0.88`, 챔피언전 `0.90 → 0.95`, 불리 상성(기대 데미지 30% 미만) 교체 확률 관장전 `0.30 → 0.45`, 챔피언전 `0.70 → 0.80`. **최선 기술 추천 강조는 연습 모드에서만** 표시하고 관장전·챔피언전에서는 숨깁니다.
- **검증**: 안드로이드 단위 테스트 **196개 전부 통과**(기존 191 + SP·난이도 테스트 5). APK versionCode 22 / versionName 2.1.1, 기존과 같은 서명(SHA-1 `A6:2C:EB:5D:83:E6:4C:99:08:9B:12:C4:CF:40:F3:54:0F:72:E9:26`).

## ⚔️ 배틀 — v2.1.0 (웹앱 v1.6.0과 같은 규칙·세이브)

- **진입**: 오늘 화면 머리말의 `🎟 N` 도전권 칩과 `⚔️ 배틀!` 버튼, 하단 탭·태블릿 레일의 `⚔️ 배틀` 탭. 배틀 기능을 끄면 탭·버튼·기록 표시가 사라지고 진행 중 배틀은 종료됩니다(배지·전적은 보존). 도감이 비면 배틀 대신 알 안내.
- **로비**: 관장전 3:3(승리 +15🪙·첫 승리 배지) · 챔피언전 6:6(승리 +25🪙·첫 승리 트로피) · 연습 3:3(부모님 설정에서 허용할 때만, 도전권 0·보상 0·기술 예고). 6슬롯 파티 편성(▲▼✕·`✨ 추천 자동 편성`·도감 그리드 등급 필터·상대 기준 상성 힌트), 파티는 도감 key 로 세이브 `battle.party` 에 저장됩니다.
- **배틀 화면**: 몬스터볼 잔여·HP 바·타입/성격/반짝 수호 칩·상태이상·기술 4버튼(상성 배지·PP·자속 ×1.5·추천 강조)·교체 시트·배속 1×/2×/빠름·그만두기(연습은 바로, 도전은 확인 후 패배 처리)·연습 기술 예고.
- **결과**: 코인(하루 상한 40🪙에서 자름)·새 배지/트로피·생존 현황·오늘 전적, 다시 도전/파티 바꾸기/오늘 할 일로. `📜 기록`에 `⚔️ 배틀` 종류로 `관장전 승리 · 갸라도스 ✨ 외 1마리 vs 불꽃이 · 8턴 · +15 🪙` 처럼 남습니다.
- **부모님 설정 → ⚔️ 배틀 설정**: 기능 ON/OFF · 도전권 지급 방식(목표 달성 시 기본 / 체크 1개당) · 하루 최대 도전권 1~5장(기본 2) · 하루 배틀 코인 상한 0~100🪙(기본 40, 10단위, 0이면 보상 없는 재미 모드) · 연습 모드 허용(기본 OFF).
- **배틀 데이터**: 웹앱과 같은 파일 `assets/battle-data.json`(체크섬 `sha256:63e4a35f…`)을 앱 시작 때 읽습니다. 포켓몬별 타입·종족값·대표 기술 4개는 PokéAPI `/pokemon/{id}` 에서 처음 한 번 불러와 `filesDir/pokeapi/cache.json` 에 캐시하고, 대표 기술 4개는 세이브 `battle.moveCache` 에도 남겨 오프라인 폴백에 씁니다(실패하면 타입별 폴백 기술).
- **검증**: 안드로이드 단위 테스트 **191개 전부 통과**(기존 158 + `BattleTest` 33). APK versionCode 21 / versionName 2.1.0, 기존과 같은 서명(SHA-1 `A6:2C:EB:5D:83:E6:4C:99:08:9B:12:C4:CF:40:F3:54:0F:72:E9:26`).
- 기존 세이브(v1)·웹앱 v1.6.0 이 쓴 세이브(v2)를 그대로 읽고 다시 씁니다. 웹 세이브 픽스처 `web-save-sample.json`·`web-save-default.json` 은 v1.6.0 형식(v2)으로 갱신하고, 웹앱이 직접 정산한 배틀 기록 픽스처 `web-save-battle.json` 을 추가했습니다.

## 도감 마일스톤 보너스·인스턴트 2배 XP — v2.0.13

- **도감 마일스톤 보너스**: 도감(컬렉션) 등록 수(`pokedex.size`, 도감 화면 카운트와 같고 이로치는 별도 항목)가 설정 단위(기본 10마리: 10·20·30…)에 도달할 때마다 보너스 코인(기본 200)을 지급하고 `📜 기록`에 `🏅 도감 N마리 달성 보너스`를 남기며 `🎉 도감 N마리 달성! +200 코인` 토스트를 띄웁니다. 설정 → 성장 설정의 **도감 마일스톤 보너스**(부모님 잠금)에서 단위(1~100, 5/10/15/20 또는 직접 입력)와 코인(0이면 끄기, 50/100/200/300 또는 직접 입력)을 정합니다. 세이브 필드는 웹앱과 같습니다 — `settings.dexMilestoneUnit`·`settings.dexMilestoneCoins`·`dexMilestone.reached`. 기존 세이브에는 기준만 `floor(도감 수 / 단위) × 단위`로 잡아 소급 지급하지 않고, 단위·코인을 바꿀 때도 현재 이하로 기준을 다시 맞춥니다.
- **인스턴트 할 일 ⭐ 2배 XP**: `오늘만 할 일 추가` 다이얼로그에 `⭐ 2배 XP` 스위치를 넣었습니다. 고정 루틴의 2배 XP와 똑같이 목록에 `⭐ 2배 XP` 배지가 붙고 XP·코인이 두 배로 적립되며, 이월돼도 유지됩니다.
- **검증**: 단위 테스트 **158개 전부 통과**(기존 146 + `DexMilestoneTest` 12). APK versionCode 20 / versionName 2.0.13, 기존과 같은 서명(SHA-1 `A6:2C:EB:5D:83:E6:4C:99:08:9B:12:C4:CF:40:F3:54:0F:72:E9:26`).

## 웹뷰 렌더링·레이아웃 근본 수정 — v2.0.12

### 1. 웹앱(v1.5.9)에서 한 일 — 원인 후보를 한 번에 다 없앰
| 증상 | 원인 후보 | 조치 |
| --- | --- | --- |
| ① 오늘의 체크리스트가 비어 보임 | 높이 계산에 쓴 `vh` 가 WebView 에서 0px → `.today-card{max-height:calc(100vh - 96px)}` 가 0 이 되어 `.checklist{flex:1;min-height:0}` 이 0px 으로 접힘(행은 그려지지만 높이 0) | 오늘 카드의 `max-height` 를 **없앴습니다** — 내용만큼 펼쳐집니다 |
| ①·② 팝업이 납작함 | 같은 이유로 `max-height:0` | 설정·도감 패널 `max-height:86%`, 시트 `min(86%,900px)`(모바일 `88%`) — 부모가 `position:fixed;inset:0` 이라 `%` 가 뷰포트로 정확히 풀립니다 |
| ② 팝업/패널 깨짐 | `backdrop-filter` + `position:fixed` + `overflow:auto` 레이어 클리핑 | 상단바·탭바·배경 오버레이·이벤트 레이어의 `backdrop-filter` 제거(단색 반투명 배경) |
| ①·② 첫 프레임 미적용 | `animation:rowIn/sheetIn/sheetUp ... both` | 체크리스트 행·도감 카드·패널의 등장 애니메이션 제거 |
| 어느 버전이 떠 있나 확인 불가 | — | 상단에 버전 배지(`v1.5.9`, 웹뷰에서는 `v1.5.9 · 웹뷰`) |

`poke-routine/test/shell.test.mjs` 가 다시 위반하지 않게 지킵니다(높이에 `vh` 금지·`backdrop-filter` 금지·패널 애니메이션 금지·오늘 카드 `max-height` 금지·버전/캐시 키 일치).

### 2. 앱에서 한 일
- **웹뷰 크기를 명시**: `layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)`.
  Compose `AndroidView` 안 WebView 의 기본 layoutParams 가 WRAP_CONTENT 이면 첫 레이아웃 높이가 0 에 가깝게 측정되고,
  그때 계산된 `vh`·`%` 높이가 굳어 버립니다(내용은 그려지는데 높이만 0).
- **첫 로드부터 캐시를 벗어남**: `WebSaveBridge.cacheBustedUrl()` = `APP_URL + "?t=" + System.currentTimeMillis()`.
  서비스 워커·HTTP 캐시 초기화(v2.0.10·v2.0.11)는 그대로 두고, 첫 화면부터 웹뷰가 들고 있던 예전 응답과 다른 주소로 엽니다.
- **`about:blank` 는 페이지가 그려진 것으로 세지 않습니다**(빈 화면으로 `ready` 가 켜져 흰 화면에 갇히는 것 방지).
- 디버그 서명: `app/build.gradle.kts` 가 `/workspace/.tools/debug.keystore`(또는 `POKE_DEBUG_KEYSTORE` 환경변수)를 쓰도록 했습니다.
  Gradle 이 자동 생성한 `~/.android/debug.keystore` 는 인증서가 달라(2A:E8:…) 태블릿 덮어쓰기 설치가 거부되던 위험을 없앴습니다.

### 3. 검증
- 단위 테스트 **146개 전부 통과**(`WebViewCacheTest` 에 3개 추가 — MATCH_PARENT·cacheBustedUrl·about:blank).
  *`WebSaveBridgeTest` 의 두 테스트는 오늘 날짜(`2026-12-17`)를 고정해 두어 날이 바뀌면 실패하던 기존 결함이라 `mergeForNative(..., todayKey = today)` 로 고쳤습니다.*
- 웹앱(v1.5.9)을 브라우저(1920×945)에서 실제로 열어 확인: 오늘 체크리스트 5줄 모두 보임(행 높이 62px·불투명도 1, 오늘 카드 `max-height:none`), 설정 패널 813px(스크롤됨, `max-height:86%`), 부모님 잠금 시트 550px, 기록 보기 시트 252px — 모두 `animation:none`, 배경은 단색 반투명.
  *이 세션의 브라우저 뷰포트는 1920×945 로 고정되어 있어 태블릿 폭(768~1023·1280×800) 자체를 재현하지는 못했습니다. 같은 `%` 규칙이 걸리는 1024px 이상 레이아웃으로 확인했습니다.*
- APK: `versionCode 19` / `versionName 2.0.12`, 서명 인증서 SHA-1 `A6:2C:EB:5D:83:E6:4C:99:08:9B:12:C4:CF:40:F3:54:0F:72:E9:26`(기존과 동일).

## 웹뷰 서비스 워커 캐시 초기화 — v2.0.11

### 1. v2.0.10 으로도 그대로였던 이유
`clearCache(true)` 와 `LOAD_NO_CACHE` 는 **HTTP 캐시**만 비웁니다. 웹뷰에는 PWA **서비스 워커**(`sw.js`)가 이미 등록되어
있을 수 있고, 그 워커가 `CacheStorage` 에 넣어 둔 예전 `index.html`·`css/app.css` 는 위 두 가지로 지워지지 않습니다.
그래서 고친 웹앱(v1.5.8)을 올려도 태블릿 웹뷰는 열 때마다 **구버전 워커가 내주는 예전 CSS** 로 화면을 그려
증상(체크리스트 투명·팝업 납작)이 100% 그대로였습니다. 웹앱 서비스 워커는 캐시를 `ignoreSearch` 로 찾기 때문에
`index.html` 의 `?v=` 쿼리를 올리는 것도 소용이 없습니다.

### 2. 바뀐 것
- 첫 화면이 뜬 뒤(`onPageFinished`) `WebSaveBridge.resetCacheScript` 를 주입합니다. 이 스크립트는
  ① `navigator.serviceWorker.getRegistrations()` 로 **등록된 워커를 모두 해제**하고
  ② `caches.keys()` / `caches.delete()` 로 **캐시 저장소를 모두 비운 뒤**
  ③ 세이브(`pokeroutine.save.v1`)를 넣고 ④ `?v=<시각>` 을 붙여 화면을 다시 엽니다.
- `unregister()`·`caches.delete()` 는 Promise 라서 **반드시 await 가 끝난 뒤에** 새로고침합니다.
  동기 `location.reload()` 를 먼저 부르면 삭제가 끝나기 전에 다시 떠 또 구버전 워커에 걸립니다.
  삭제가 응답하지 않아도 화면이 멈춰 있지 않도록 4초 안전장치를 두었습니다.
- `ServiceWorkerController.getInstance().serviceWorkerWebSettings.cacheMode = LOAD_NO_CACHE` — 워커가 대신 받아 오는
  요청도 캐시를 쓰지 않습니다(API 24+, minSdk 26 이라 늘 있습니다).
- 웹뷰 모드에는 오프라인 PWA 캐시가 필요 없습니다(세이브는 네이티브에 있고, 열 때마다 주고받습니다).
  네이티브 저장소(`localStorage` 의 세이브)는 지우지 않습니다.
- `WebViewCacheTest` 9개로 지킵니다(위 3개 + 서비스 워커 해제·캐시 삭제·await 뒤 새로고침·세이브 원문 보존).

### 3. 검증
- 단위 테스트 **143개 전부 통과**.
- 생성된 초기화 스크립트를 그대로 떼어 node 로 문법 검사(`--check`)하고, 목(mock) 위에서 실행해
  **워커 해제·캐시 삭제가 모두 끝난 뒤에 새로고침**되는 것과 4초 안전장치를 확인했습니다.
- 실제 Chromium(데스크톱 브라우저)에서 같은 스크립트를 실행해 등록 워커 1개 해제·캐시 2개 삭제·남은 캐시 0개를 확인했고,
  다시 연 화면이 네트워크에서 받은 `css/app.css?v=20261217g`(**dvh 0건**)로 그려지는 것까지 봤습니다.

## 웹뷰 캐시 비우기 — v2.0.10

### 1. 왜 필요한가
웹앱 v1.5.8 에서 CSS 의 동적 뷰포트 단위(높이를 브라우저 주소창 유무에 맞춰 계산하는 단위)를 없앴습니다.
태블릿의 Android System WebView 가 그 단위를 **문법상 지원하는 것으로 파싱하면서 0px 로 평가**해,
설정·부모님 잠금 팝업의 `max-height` 가 0 이 되고 `padding` 높이(약 40px)만 남아 납작한 띠가 되던 문제였습니다.
그런데 웹앱을 고쳐 올려도 **웹뷰 캐시에 남아 있던 예전 CSS** 가 계속 나와 증상이 그대로였습니다.

### 2. 바뀐 것
- 웹뷰를 만들 때 `clearCache(true)` 로 HTTP 캐시를 비우고 **페이지를 열기 전에** 끝냅니다.
- `WebSettings.cacheMode = LOAD_NO_CACHE` — 캐시를 비운 뒤에도 남은 응답을 쓰지 않고 매번 새로 받습니다.
  웹뷰 모드에 들어갈 때만 쓰는 화면이라 매번 받는 비용은 감당할 만합니다.
- `WebViewCacheTest` 9개로 지킵니다(v2.0.11 에서 서비스 워커·캐시 저장소 점검을 더했습니다).

### 3. 검증
- 단위 테스트 전부 통과.

## 웹뷰 모드 화면·팝업 수정 — v2.0.9

### 1. `⇄ 네이티브로` 플로팅 칩 제거 → 설정 안의 버튼으로
웹뷰 우측 상단에 떠 있던 칩이 웹앱 상단바의 `⚙️ 설정` 버튼을 가려서 없앴습니다.
대신 `WebView.addJavascriptInterface(ScreenBridge, "AndroidScreenBridge")` 를 붙였고, 웹앱(v1.5.7) 설정 화면 맨 위에
`window.AndroidScreenBridge` 가 있을 때만 보이는 **`📱 네이티브 모드로 전환`** 버튼이 생깁니다(일반 브라우저에서는 안 보입니다).
누르면 `localStorage` 의 세이브를 읽어 검증한 뒤 네이티브 화면으로 돌아갑니다. 휴대폰 **뒤로 가기**도 그대로 네이티브 복귀입니다.

### 2. 태블릿 웹뷰가 깨지던 원인과 수정
- **WebView 설정**: `useWideViewPort = true`, `loadWithOverviewMode = true`, `textZoom = 100`, 확대·축소 끔.
  이 셋이 빠져 있으면 웹뷰가 뷰포트 메타를 무시하고 글자를 자동 확대(text autosizing)해 레이아웃이 흐트러집니다.
- **웹앱 CSS(v1.5.7)**: 등장 애니메이션이 `opacity:0` 에서 시작하는데 `animation-fill-mode:both` 라서, 애니메이션 시계가
  멈춘 환경에서는 **오늘의 체크리스트가 통째로 투명**(행은 자리를 차지)해지고 **부모님 잠금·설정·도감 팝업이 반투명하게 깨져**
  보였습니다. 등장 연출을 `transform` 만 쓰도록 바꿨습니다(높이 단위는 v2.0.10 의 웹앱 v1.5.8 에서 정리).
- 시스템 바: 액티비티가 edge-to-edge 가 아니라(시스템 바를 비켜 쓰는 창) 웹뷰가 상태바·내비게이션 바를 가리지 않습니다.
  웹뷰 상단이 잘리지 않도록 인셋 패딩을 덧대지 않았습니다(덧대면 오히려 여백이 생깁니다).

### 3. 검증
- 단위 테스트 134개 전부 통과(`ScreenBridgeTest` 3개 신규).
- 웹앱은 태블릿 가로 1280×800 · 세로 800×1280 두 크기로 오늘 화면·부모님 잠금·설정·도감을 브라우저에서 실제로 열어 스크린샷으로 확인했습니다.

## 태블릿 UI · 웹뷰 모드 — v2.0.8

### 1. 태블릿 전용 UI (시안 A) — 폰 화면은 그대로

분기는 `ui/TabletLayout.kt` 한 곳에서 한다. **폰(`screenWidthDp < 600`)은 v2.0.7 의 하단 `NavigationBar`·레이아웃을
한 줄도 바꾸지 않았고**, 폰을 가로로 돌려 폭이 900dp 를 넘겨도 가장 좁은 폭으로 판단해 폰 화면을 유지한다.

- **레일**: 태블릿(가장 좁은 폭 ≥ 600dp)은 가로·세로 모두 좌측 `NavigationRail`(오늘·월별·기록·도감·설정 +
  아래 코인·사탕 지갑·부모님 잠금·마지막 저장 시각). 폭 96dp(가로) / 88dp(세로).
- **오늘**: 가로(≥ 900dp)는 2단 — 왼쪽 스테이지 카드(상점·사탕 바로가기) + '이번 주 달성률' 미니 카드(월~일 막대·⭐·오늘 표시),
  오른쪽 '오늘의 체크리스트'(＋할 일 추가, 목록만 안에서 스크롤, 맨 아래 목표 보상 배너). 세로 태블릿은 레일 + 1단 흐름.
- **도감**: 넓은 화면은 3단 — 왼쪽 필터(세대·등급·단계 + 오늘의 도감 목표), 가운데 5~6열 그리드,
  오른쪽 상세 패널(상세 카드·진화 라인·진행도·사탕 안내). 세로 태블릿은 필터를 위에 펼치고 상세는 다이얼로그.
- **월별 기록·설정**은 넓은 화면에서 두 열, **기록**은 최대 폭 980dp 가운데 정렬로 정리.

### 2. 웹뷰 모드 ↔ 네이티브 모드 (서은이용)

설정 → **화면 모드**에서 `📱 네이티브 모드` / `🌐 웹뷰 모드`를 고른다(SharedPreferences `poke_screen_mode`, 앱을 다시 켜도 유지).

- **웹뷰 모드**: `https://jeonghunkim85.github.io/poke-routine/` 을 전체 화면 WebView 로 띄우고,
  오른쪽 위 작은 **`⇄ 네이티브로`** 칩(또는 뒤로 가기)으로 돌아온다. 인터넷이 없어 페이지를 못 열면
  '다시 시도 / 네이티브로' 안내가 뜬다.
- **네이티브 → 웹뷰**: 화면에 들어갈 때 `SaveCodec.storageText(state)` 를
  `WebView.evaluateJavascript("localStorage.setItem('pokeroutine.save.v1', …); location.reload()")` 로 넣고 새로고침한다.
  그래서 웹앱이 처음 뜨는 순간부터 코인·도감·오늘 루틴이 네이티브와 같다.
- **웹뷰 → 네이티브**: 20초마다·앱이 화면에서 내려갈 때(ON_STOP)·`⇄ 네이티브로` 를 누를 때
  `localStorage.getItem('pokeroutine.save.v1')` 을 읽어 `WebSaveBridge.decide` 로 검증한 뒤 적용하고,
  `SaveStore` 에 저장 + `WidgetSync.push`(홈 위젯) + 진행/코인 정산까지 한 번에 맞춘다.
- **덮어쓰기 방지**: 빈 값·`null`·JSON 아님·포켓루틴 형식 아님·**기록/도감/코인이 모두 빈 새 세이브**는 적용하지 않는다.
  저장 시각만 다른 같은 내용도 다시 저장하지 않는다. PIN(`security`)·Drive 설정(`sync`)은 웹뷰가 아니라 **이 기기 것**을 지킨다.

## 고정 루틴 편집 크래시 수정 · 업데이트 링크 · 탭 점프 — v2.0.7

**고정 루틴 수정(그리고 ＋ 루틴 추가)을 누르면 앱이 죽던 문제**를 고쳤습니다. 원인은 `ui/Dialogs.kt` 의
`RoutineEditorDialog` 로, 바깥 `Column(Modifier.verticalScroll(...))`(171줄) 안에 아이콘 목록을
`Row(Modifier.verticalScroll(...))`(181줄)로 또 넣어 둔 것이었습니다. `Modifier.verticalScroll` 은 자식을
**maxHeight = Infinity** 로 측정하므로, 그 안의 같은 방향 스크롤은 `checkScrollableContainerConstraints` 가

> `IllegalStateException: Vertically scrollable component was measured with an infinity maximum height
> constraints, which is disallowed.`

를 던지고, 다이얼로그가 처음 그려지는 순간 프로세스가 종료됩니다(화면이 열리자마자 크래시).
아이콘 줄은 가로 목록이므로 **`horizontalScroll`** 로 바꿨습니다 — 크래시가 사라지고 이모지 20개가 실제로 가로로 넘어갑니다.

- 같은 실수가 다시 들어오지 않도록 `ScrollNestingTest.kt` 가 UI 소스에서 **같은 방향 스크롤 중첩**을 찾아 실패합니다.
- 오늘 화면의 `AddItemDialog` 아이콘 줄도 같은 모양이었지만 바깥이 스크롤이 아니라 크래시는 없었습니다(스크롤만 안 됐음) — 함께 가로 스크롤로 고쳤습니다.
- 고정 루틴 편집의 상태 전이(추가·수정·켜기/끄기·삭제가 오늘 체크리스트에 반영되는 규칙)를 `RoutineEditTest.kt`(18개)로 고정했습니다.

**설정 → 정보 맨 아래에 `⬆️ 업데이트 확인 (GitHub Releases)` 버튼**을 넣었습니다. 누르면 브라우저로
<https://github.com/jeonghunkim85/jeonghunkim85.github.io/releases> 가 열려 새 APK 를 받아 덮어 설치할 수 있습니다
(버전 표기도 `BuildConfig.VERSION_NAME` 을 쓰도록 바꿔 v2.0.1 로 굳어 있던 것을 없앴습니다).

**포켓몬 탭 점프** — 웹앱의 css `@keyframes jump`(.55s) 를 그대로 옮겨, 스프라이트를 누르면 위로 26dp 떴다가
내려오며 살짝 커졌다 작아지는 움직임(0%→32% −26dp·1.06 → 62% 0·0.97 → 80% −8dp → 100%)이 재생됩니다.
말풍선은 지금처럼 함께 뜹니다.

## 도감 미보유 우선 — v2.0.6

알에서 종을 뽑을 때(`PokeApi.pickRandomSpeciesId`·`pickEggSpeciesId`)와 분기 진화에서 다음 단계를 고를 때
(`PokeApi.pickEvolutionBranch`) **도감에 아직 없는 종을 먼저** 고릅니다. `Game.ownedSpeciesIds(state)` 가
도감 항목의 `speciesId` 를 모아 `ownedIds` 로 넘깁니다.

- 등급별 알: 그 등급 조건(포획률)을 만족하는 미보유 종만 먼저 뽑고, 하나도 없으면(다 모았으면) 전체에서 뽑습니다.
- 분기 진화: ① 직접 미보유 진화형 ② 그 단계는 이미 있어도 더 아래(손자 이하)에 미보유 진화형이 있는 분기를
  우선 후보로 묶고, 분기 전체를 다 모았을 때만 모든 갈래에서 무작위로 고릅니다(이브이 8종·개무소·랄토스 등).
- 세이브 스키마는 그대로입니다 — 도감은 이미 `speciesId` 를 저장하고 있어 추가 필드가 없습니다.

## 기록 보기 — v2.0.4

하단 탭 **📜 기록**(오늘 화면 머리의 `📜 기록` 버튼으로도 이동)에서 **아이템 획득·사용·되팔기와 포켓몬 획득**을
**오늘 · 어제 · 그제 …** 날짜별 카드로 봅니다. 부모님 잠금 없이 누구나 열람(읽기 전용)할 수 있습니다.

- **무엇이 쌓이나**: 상점 구매(이상한 사탕·성격 민트·등급별 알·빛나는 부적), 하루 목표 100% 달성 보너스(🍬+30🪙),
  가방 사용(사탕 XP·민트 성격 변경·알 교체), 되팔기, 그리고 **부화(30%)·1차/2차 진화(60·85%)·졸업(100%)**.
  포켓몬 항목은 **도감 새 등록인지**를 `새 등록` 배지로 구분하고, 이로치는 `이로치`로 표시합니다.
- **보관**: 세이브 `history` 배열(최신이 앞). 최근 **7일**을 보여 주고, **최근 3일 기록은 어떤 경우에도 자르지 않습니다** —
  전체 200건 상한을 넘으면 그보다 오래된 것부터 덜어냅니다(`game/History.prune`).
- **세이브 호환**: `history` 필드가 없는 예전 세이브(v1.5.2·v2.0.3)는 빈 목록으로 열리고, 웹앱이 쓴 기록을
  그대로 읽고 웹앱이 다시 읽을 수 있는 모양으로 씁니다(SaveCompatTest 가 확인).

## 체크 완료 표시 — v2.0.3

오늘 탭에서 체크해도 완료/미완료 구분이 잘 안 되던 문제를 고쳤습니다.

- **체크 표시**(`ui/Components.kt` `CheckCircle`): 30dp 동그라미 + `Text("✓")` → **40dp 둥근 사각형(12dp)** 에
  **Canvas `drawPath` 로 직접 그린 흰 체크마크**(선 2.8dp, 둥근 끝·연결)로 바꿨습니다. 폰트 패딩·해상도 때문에
  체크가 작거나 잘려 보이던 원인이 사라집니다. 정시 완료 `#10B981`, 지각 완료 `#F59E0B`, 미완료는 흰 배경 + `#D5CBB8` 1.8dp 테두리.
- **행 카드**(`ui/TodayScreen.kt` `ChecklistRow`): 간격 2dp → **6dp**, 상태별 배경 + 1dp 테두리를 넣었습니다(웹앱 `app.css` 기준).

| 상태 | 배경 | 테두리 | 제목 |
| --- | --- | --- | --- |
| 정시 완료 `done` | `#E6F7EE` | `#BBEAD2` | `#0E7A53` |
| 지각 완료 `late` | `#FFF7E6` | `#F4D99A` | `#92610B` |
| 미완료 `missed` | `#FAFAFA` | `#E5E5E5` | 흐린 회색 + 취소선 |
| 마감 임박·지남 | `#FFF1E6` | `#FFD3AE` | 그대로 |

- 메타 영역: 정시 완료 항목에 **`완료` 초록 배지**(`#D1FAE5`/`#065F46`)와 진한 초록 `HH:mm 완료` 시각을 함께 표시합니다.
- 체크리스트 루프에 `key(it.id, it.status, it.completedAt, it.xpEarned, rev)` 를 넣어 상태가 바뀔 때 행이 확실히 다시 그려지게 했습니다.
- 세이브 JSON 스키마는 그대로입니다(v1.5.1·v2.0.1·v2.0.2 세이브와 호환).

## 포켓몬 등급 배지 — v2.0.2

스테이지 카드(부화한 뒤)·도감 그리드·도감 상세에 그 포켓몬의 등급을 **일반 · 고급 · 희귀 · 전설 · 환상** 칩으로 보여 줍니다.
판별은 웹앱 `js/api.js` 의 `getSpeciesRarity` 와 **100% 같은 기준**입니다(`PokeApi.Rarity`).

| 등급 | 조건(PokéAPI `pokemon-species`) | 색 |
| --- | --- | --- |
| 환상 `mythical` | `is_mythical = true` | 로즈/핑크 |
| 전설 `legendary` | `is_legendary = true` | 보라·골드 |
| 희귀 `rare` | `capture_rate ≤ 45` | 파랑 |
| 고급 `uncommon` | `capture_rate ≤ 120` | 초록 |
| 일반 `common` | 그 외 | 중립 회색 |

- 색은 웹앱 css 의 `.rar-*` 와 같은 색감(`ui/Components.kt` `rarityColors`).
- 종 정보는 `PokeApi.species()` 로 받아 오고, 받기 전에는 배지를 그리지 않습니다(스프라이트처럼 늦게 채워짐).
- **캐시 호환**: `filesDir/pokeapi/cache.json` 의 예전 레코드에 `isLegendary`·`isMythical`·`captureRate` 가 없으면
  그 레코드를 쓰지 않고 PokéAPI 에서 다시 받아 채웁니다(`isRarityComplete`). 기존 `cap`·`legendary` 는 그대로 남아
  알 등급 가중치(`pickRandomSpeciesId`)가 예전과 똑같이 동작합니다.
- **세이브 JSON 스키마는 그대로**입니다(v1.5.1·v2.0.1·v2.0.2 세이브와 호환). 등급은 세이브에 저장하지 않고 PokéAPI 에서 언제든 다시 계산합니다.

  (v2.0.4 에서 `history` 필드가 더해졌습니다 — 없던 세이브는 빈 목록으로 열립니다.)

## 홈 화면 위젯 (v1.0.4 기능 계승)

- 배경 투명 · 글자 없는 포켓몬 그림 하나, **1×1 한 칸부터 2×2·3×2 까지** 자유롭게(`minWidth/minHeight 48dp`, `resizeMode=horizontal|vertical`)
- Showdown GIF 에서 8프레임 추출 → 알파 합집합으로 잘라 **Nearest-Neighbor 정수 배(3·2·1)** 로 키워
  `ViewFlipper`(180ms)로 넘긴다(8장 합계 850KB 이하 — RemoteViews 바인더 한도 방어)
- 앱에서 부화·진화·체크·아이템 사용·날짜 전환 등 상태가 바뀔 때마다 `WidgetSync.push()` 가 즉시 갱신
- 알 단계이거나 그림이 없으면 투명 배경의 알 그림(`widget_egg.xml`)만 보여 준다

## Google Drive 동기화 — v2.0.1 에서 켰습니다

웹앱은 Google Identity Services(웹 OAuth 클라이언트)로 Drive `appDataFolder` 의 `poke-routine-save.json` 을 백업합니다.
네이티브는 같은 파일·같은 숨김 공간을 쓰지만 **토큰을 받는 방식이 다릅니다**.

**왜 커스텀 URI 스킴(PKCE)을 안 쓰는가**: Cloud Console 의 Android 유형 클라이언트는 커스텀 URI 스킴
(`com.googleusercontent.apps.…:/oauth2redirect`) 리디렉션이 **기본 비활성**이라, 그 방식으로 승인 URL 을 열면
Google 이 `400 invalid_request — Custom URI scheme is not enabled for your Android client` 로 거절합니다(실제로 확인).
콘솔의 *Advanced settings → Enable custom URI scheme* 을 켜면 되지만 Google 이 "권장하지 않음, Android 지원 종료"라고 적은
설정이고 앱 위장 위험이 있습니다. 그래서 이 앱은 **Google 이 Android 에 권장하는 `AuthorizationClient`**
(`com.google.android.gms:play-services-auth`)로 승인합니다 — 패키지 이름 + 서명 SHA-1(정확히 Android 클라이언트를 만들 때
등록한 그 값)으로 앱을 확인하므로 **콘솔을 더 건드릴 필요가 없고, 매니페스트에 리디렉션 intent-filter 나 추가 권한도 필요 없습니다.**

- 등록된 Android 클라이언트: `153898637235-k460i1tt9s1dpv3jspvimthql9780mpk.apps.googleusercontent.com`
  (프로젝트 `poke-routine` 153898637235 · 패키지 `io.github.jeonghunkim85.pokeroutine` ·
  SHA-1 `A6:2C:EB:5D:83:E6:4C:99:08:9B:12:C4:CF:40:F3:54:0F:72:E9:26`)
- **전제 조건**: 기기에 Google Play 서비스와 로그인된 Google 계정. 동의 화면이 '테스트' 상태이므로 테스트 사용자
  (`shockshot@gmail.com`·`seoeun177320@gmail.com`)로 로그인돼 있어야 승인됩니다.
- 동작:
  1. 설정 → **Google 계정 연결** → Google 승인 화면(처음 한 번) → 계정 정보를 세이브 `sync` 에 기록
  2. 연결 직후 Drive 최신 상태를 확인해 **새 파일이면 올리고, Drive 가 최신이면 내려받고, 양쪽 다 바뀌었으면 물어봅니다**
  3. **자동 동기화**: 체크·소급·설정 변경으로 저장이 일어나면 2.5초 뒤 조용히 올립니다(내용이 그대로면 건너뜀).
     다른 기기가 먼저 Drive 를 바꿨으면 자동으로 덮지 않고 다음 확인/수동 동기화 때 물어봅니다.
  4. **지금 백업** / **Drive에서 불러오기**(덮어쓰기 전 미리보기 확인) / **연결 해제**(Google 쪽 권한도 회수, Drive 파일은 보존)
- 토큰은 **기기 파일에 저장하지 않고 앱 메모리에만** 둡니다. 앱을 다시 켜면 Google 이 '이미 승인됨'으로 답해 조용히 새 토큰을 주므로
  자동 동기화가 이어집니다(브라우저 로그인 창이 다시 뜨지 않습니다).
- PIN·동기화 설정은 웹앱과 같이 세이브 내보내기/Drive 백업에 넣지 않습니다(기기별 설정).
- Drive 를 쓸 수 없는 기기에서는 예전처럼 **설정 → 세이브 → 파일로 내보내기 / 파일에서 불러오기**로 옮기고,
  웹앱이 Drive 에 올린 백업 파일도 그대로 불러올 수 있습니다.

`drive/GoogleDrive.kt` 의 PKCE 함수(`newAuthRequest`·`exchangeCode`·`redirectUri`)는 콘솔에서 커스텀 URI 스킴을 켠 경우를 위한
예전 경로로 남겨 두었고(`ANDROID_CLIENT_ID`·`ANDROID_SHA1` 상수가 그 클라이언트 정보), 실제 승인은 `drive/DriveAuth.kt` 가 맡습니다.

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
