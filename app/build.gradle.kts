plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("app.cash.paparazzi") // renders screen previews on the computer (gradle recordPaparazziDebug)
}

android {
    namespace = "com.phenix.duocompanion"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.phenix.duocompanion"
        minSdk = 29
        targetSdk = 34
        // CI passes -PversionCode=<100 + run number>; local builds use 12.
        val vc = (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: 12
        versionCode = vc
        versionName = "0.$vc"
        ndk { abiFilters += "arm64-v8a" } // the Duo is 64-bit ARM; keeps the APK small
    }

    // Fixed debug key so each new build installs over the old one.
    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("debug") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    testImplementation("junit:junit:4.13.2")
}
