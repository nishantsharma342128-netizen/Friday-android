package com.nishant.jarvis

import java.util.Locale

/**
 * v1.13: "app chahiye" → an Android Studio project (Kotlin + Jetpack Compose) that ships the EDITH web app offline inside
 * assets/www and shows it full screen, plus a GitHub Actions workflow that builds the APK for free in the cloud.
 * Pure: returns path → text. The phone cannot compile Kotlin itself (no JDK/Gradle/SDK on the device).
 */
object EdithAndroid {
    fun pkgFor(name: String): String {
        val s = name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "").let { if (it.isEmpty() || it[0].isDigit()) "app$it" else it }.take(24)
        return "com.phonetocode.$s"
    }

    fun project(p: Edith.Project, webFiles: Map<String, String>): Map<String, String> {
        val pkg = pkgFor(p.name)
        val name = p.name.replace("\"", "").replace("<", "").replace("&", "and").ifBlank { "My App" }
        val color = Edith.themeColor(p).let { if (Regex("^#[0-9a-fA-F]{6}$").matches(it)) it else "#7C3AED" }
        val out = LinkedHashMap<String, String>()
        out["settings.gradle.kts"] = """
pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "${Edith.safeName(name)}"
include(":app")
""".trimStart()
        out["build.gradle.kts"] = """
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}
""".trimStart()
        out["gradle.properties"] = "org.gradle.jvmargs=-Xmx2048m\nandroid.useAndroidX=true\nkotlin.code.style=official\n"
        out["app/build.gradle.kts"] = """
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "$pkg"
    compileSdk = 35
    defaultConfig {
        applicationId = "$pkg"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.webkit:webkit:1.12.1")
}
""".trimStart()
        out["app/src/main/AndroidManifest.xml"] = """
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <uses-permission android:name="android.permission.INTERNET" />
    <application
        android:label="$name"
        android:icon="@drawable/ic_launcher"
        android:theme="@android:style/Theme.Material.NoActionBar">
        <activity android:name=".MainActivity" android:exported="true" android:configChanges="orientation|screenSize|keyboardHidden">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
""".trimStart()
        val pkgDir = pkg.replace('.', '/')
        out["app/src/main/java/$pkgDir/MainActivity.kt"] = """
package $pkg

import android.annotation.SuppressLint
import android.os.Bundle
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader

/** Made by JARVIS (JARVIS app). Shows the web app from assets/www full screen, offline, with real https origin. */
class MainActivity : ComponentActivity() {
    private var web: WebView? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this)).build()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { val w = web; if (w != null && w.canGoBack()) w.goBack() else finish() }
        })
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF${color.removePrefix("#").uppercase(Locale.ROOT)})) {
                    AndroidView(modifier = Modifier.fillMaxSize().systemBarsPadding(), factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) = loader.shouldInterceptRequest(request.url)
                            }
                            loadUrl("https://appassets.androidplatform.net/assets/www/${p.entry}")
                            web = this
                        }
                    })
                }
            }
        }
    }
}
""".trimStart()
        out["app/src/main/res/drawable/ic_launcher.xml"] = """
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
    <path android:fillColor="$color" android:pathData="M18,6h72a12,12 0,0 1,12 12v72a12,12 0,0 1,-12 12h-72a12,12 0,0 1,-12 -12v-72a12,12 0,0 1,12 -12z" />
    <path android:fillColor="#FFFFFF" android:pathData="M38,34l-16,20 16,20 5,-4 -13,-16 13,-16zM70,34l-5,4 13,16 -13,16 5,4 16,-20zM58,28l-14,52 6,2 14,-52z" />
</vector>
""".trimStart()
        for ((k, v) in webFiles) if (k != "sw.js") out["app/src/main/assets/www/$k"] = v
        out[".github/workflows/build-apk.yml"] = """
# JARVIS: push this project to GitHub → Actions tab → the APK appears under "Artifacts" (free, no laptop).
name: Build APK
on:
  push:
  workflow_dispatch:
jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: 17
      - uses: gradle/actions/setup-gradle@v4
        with:
          gradle-version: "8.10.2"
      - name: Build debug APK
        run: gradle assembleDebug --no-daemon
      - uses: actions/upload-artifact@v4
        with:
          name: ${Edith.safeName(name)}-apk
          path: app/build/outputs/apk/debug/*.apk
""".trimStart()
        out[".gitignore"] = ".gradle/\nbuild/\napp/build/\nlocal.properties\n*.jks\n*.keystore\n"
        out["README.md"] = """
# $name — Android app (made by JARVIS)

Ye Android Studio project hai (Kotlin + Jetpack Compose). App ke andar tumhari web app `app/src/main/assets/www/` mein offline chalti hai.

## Phone se APK banana (free, laptop nahi chahiye)
1. github.com pe naya repository banao (phone browser mein "Desktop site" on karo).
2. "Add file → Upload files" se is ZIP ke andar ka sab kuch upload karo (folder structure same rakho, `.github` folder bhi).
3. "Actions" tab kholo → "Build APK" workflow chalega (5-8 min).
4. Workflow kholo → neeche "Artifacts" mein APK zip download karo → unzip → install.

## Android Studio (laptop ho to)
File → Open → ye folder → Run.

Design badalna ho to JARVIS mein JARVIS se bolo, phir naya ZIP export karo.
""".trimStart()
        return out
    }
}
