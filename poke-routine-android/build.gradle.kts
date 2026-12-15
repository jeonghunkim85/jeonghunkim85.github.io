// 루트 빌드 파일 — 플러그인 버전만 선언하고 각 모듈에서 적용한다.
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    // Kotlin 2.0 부터 Compose 컴파일러는 이 플러그인이 담당한다(Kotlin 버전과 같아야 함).
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}
