plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.suzu.downloader"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.suzu.downloader"
        minSdk = 26
        targetSdk = 37
        val resolvedVersionCode = (project.findProperty("APP_VERSION_CODE") as? String
            ?: System.getenv("APP_VERSION_CODE"))?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val resolvedVersionName = (project.findProperty("APP_VERSION_NAME") as? String
            ?: System.getenv("APP_VERSION_NAME"))?.takeIf { it.isNotBlank() } ?: "1.0"
        versionCode = resolvedVersionCode
        versionName = resolvedVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    val keystorePath = (project.findProperty("KEYSTORE_FILE") as? String)
        ?: System.getenv("KEYSTORE_FILE")
    val keystorePassword = (project.findProperty("KEYSTORE_PASSWORD") as? String)
        ?: System.getenv("KEYSTORE_PASSWORD")
    val signingKeyAlias = (project.findProperty("KEY_ALIAS") as? String)
        ?: System.getenv("KEY_ALIAS")
    val signingKeyPassword = (project.findProperty("KEY_PASSWORD") as? String)
        ?: System.getenv("KEY_PASSWORD")
    val hasReleaseSigning = !keystorePath.isNullOrBlank() &&
        file(keystorePath).exists() &&
        !keystorePassword.isNullOrBlank() &&
        !signingKeyAlias.isNullOrBlank() &&
        !signingKeyPassword.isNullOrBlank()

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(keystorePath!!)
                storePassword = keystorePassword
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.coil.compose)
    implementation(libs.coil.video)
    implementation(libs.coil.gif)

    // Architecture & ViewModel
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    // Room Database
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // WorkManager
    implementation(libs.work.runtime.ktx)

    // Networking & Parser
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.okhttp.dnsoverhttps)
    implementation(libs.jsoup)

    // DataStore Preferences
    implementation(libs.datastore.preferences)

    // YouTube Extractor (NewPipeExtractor)
    implementation("com.github.teamnewpipe:NewPipeExtractor:v0.27.1")

    // Jetpack Media3 (ExoPlayer, UI, MediaSession, HLS, DASH, OkHttp DataSource)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.media3.session)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.nextlib.media3ext)

    // Biometric Authentication
    implementation(libs.androidx.biometric)

    // AndroidX WebKit (WebViewCompat, ProxyController) & Custom Tabs
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.browser)
}