plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.osbin.tumbao"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.osbin.tumbao"
        minSdk = 24
        targetSdk = 35
        versionCode = 21
        versionName = "0.9.6"
    }

    // En GitHub Actions la llave viene del secreto TUMBAO_KEYSTORE_B64 (ver README); en tu PC, la de debug.
    val ciKeystore = System.getenv("TUMBAO_KEYSTORE")?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (ciKeystore != null) create("tumbao") {
            storeFile = ciKeystore
            storePassword = System.getenv("TUMBAO_KEYSTORE_PASSWORD") ?: "android"
            keyAlias = System.getenv("TUMBAO_KEY_ALIAS") ?: "androiddebugkey"
            keyPassword = System.getenv("TUMBAO_KEY_PASSWORD") ?: "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Misma llave siempre = se puede actualizar encima sin desinstalar.
            signingConfig = if (ciKeystore != null) signingConfigs.getByName("tumbao") else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true // NewPipeExtractor lo necesita
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    testOptions {
        unitTests.all { t ->
            System.getProperty("pachanga.serve")?.let { t.systemProperty("pachanga.serve", it) }
            System.getProperty("tv.serve")?.let { t.systemProperty("tv.serve", it) }
            System.getProperty("dlna.mock")?.let { t.systemProperty("dlna.mock", it) }
        }
    }
    // Un APK por procesador (yt-dlp trae Python nativo; universal pesaría el triple)
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = false
        }
    }
    packaging {
        jniLibs { useLegacyPackaging = true } // yt-dlp/Python se ejecutan como programas: deben quedar extraídos
        resources.excludes += setOf("META-INF/*.md", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/DEPENDENCIES")
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")

    val composeBom = platform("androidx.compose:compose-bom:2025.05.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.core:core-ktx:1.16.0")

    val media3 = "1.6.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    // Transmitir a la TV: Google Cast (Chromecast / Google TV) + lista de dispositivos
    implementation("com.google.android.gms:play-services-cast-framework:22.1.0")
    implementation("androidx.mediarouter:mediarouter:1.7.0")
    implementation("androidx.media3:media3-session:$media3")
    implementation("androidx.media3:media3-datasource-okhttp:$media3")

    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.27.2")
    // yt-dlp (con Python incluido) — mismo motor que MultiDownloader
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.palette:palette-ktx:1.0.0")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("androidx.webkit:webkit:1.12.1")
    // Pachanga: servidor web local, QR y escáner
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0") { isTransitive = false }
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.google.guava:guava:33.4.8-android")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250107")
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}
