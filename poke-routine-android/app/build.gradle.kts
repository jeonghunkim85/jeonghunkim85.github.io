plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.jeonghunkim85.pokeroutine"
    compileSdk = 34

    defaultConfig {
        applicationId = "io.github.jeonghunkim85.pokeroutine"
        minSdk = 26
        targetSdk = 34
        versionCode = 19
        versionName = "2.0.12"
    }

    /* 디버그 서명 — 태블릿에 덮어쓰기 설치하려면 지금까지의 모든 빌드와 **같은 인증서**(SHA-1 A6:2C:EB…)여야 한다.
       Gradle 이 자동으로 만드는 `~/.android/debug.keystore` 는 기다라 인증서가 달라 설치가 거부되므로,
       저장소에 둔 키스토어(`POKE_DEBUG_KEYSTORE` 환경변수 또는 `/workspace/.tools/debug.keystore`)를 쓴다.
       그 파일이 없는 환경에서는 예전처럼 Gradle 기본 디버그 키를 쓴다(빌드는 그대로 동작). */
    val debugKeystore = (System.getenv("POKE_DEBUG_KEYSTORE") ?: "/workspace/.tools/debug.keystore")
        .let { file(it) }
        .takeIf { it.isFile }

    signingConfigs {
        if (debugKeystore != null) {
            getByName("debug") {
                storeFile = debugKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/DEPENDENCIES")
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")

    // 포켓몬 스프라이트 — GIF(5세대 애니메이션)를 그대로 재생하고 디스크 캐시까지 맡는다.
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-gif:2.7.0")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // Google 계정 승인 — Google 이 Android 에 권장하는 AuthorizationClient(패키지명+서명으로 앱 확인)
    implementation("com.google.android.gms:play-services-auth:21.2.0")
    // 세이브 JSON — 웹앱(localStorage/Drive)과 같은 모양을 그대로 읽고 쓴다.
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    testImplementation("junit:junit:4.13.2")
}
