import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// Release signing is read from keystore.properties (not part of the source zip).
val ks = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.isFile) f.inputStream().use { load(it) }
}

android {
    namespace = "com.mazharansari.lumi"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.mazharansari.lumi"
        minSdk = 26
        targetSdk = 36
        versionCode = 82
        versionName = "2.9.61"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    signingConfigs {
        if (ks.isNotEmpty()) create("release") {
            storeFile = file(ks.getProperty("storeFile"))
            storePassword = ks.getProperty("storePassword")
            keyAlias = ks.getProperty("keyAlias")
            keyPassword = ks.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
    defaultConfig { externalNativeBuild { cmake { cppFlags += "-std=c++17" } } }
    packaging { jniLibs.useLegacyPackaging = true; resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/*.version", "DebugProbesKt.bin", "kotlin-tooling-metadata.json") }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.02.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    // Glass blur (Apache-2.0): real backdrop blur via RenderEffect on API 31+, translucent fallback below
    implementation("dev.chrisbanes.haze:haze:1.6.10")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    // 2.3: WebSockets for Higgs live speech and Gemini Live (Apache-2.0)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // 2.3: Kokoro offline voice through sherpa-onnx (Apache-2.0), and tar.bz2 unpacking for its model (Apache-2.0)
    implementation(files("libs/sherpa-onnx-2.0.4.aar"))
    implementation("org.apache.commons:commons-compress:1.27.1")
    // 2.3: Room storage for chats, bots, settings and memory (Apache-2.0)
    implementation("androidx.room:room-runtime:2.8.4")
    // PDF text extraction, all pages, on-device (Apache-2.0): scanned PDFs fall back to Gemini/page images
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    ksp("androidx.room:room-compiler:2.8.4")
}
