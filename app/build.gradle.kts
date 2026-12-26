import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.barta.keyboard"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.barta.keyboard"
        minSdk = 29
        targetSdk = 35
        versionCode = 42
        versionName = "0.7.17"
    }

    // One fixed signing key, so every build installs as an update over the last one and the
    // phone keeps Barta's settings. (A different key forces an uninstall.) It is a copy of this
    // PC's Android Studio debug key, the key the first install used. The file stays on the PC and
    // is not in git (.gitignore); without it, builds use the normal Android debug key.
    val bartaKeystore = rootProject.file("keystore/barta-debug.keystore")
    signingConfigs {
        getByName("debug") {
            if (bartaKeystore.exists()) {
                storeFile = bartaKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    // WebSocket for Gemini's live transcription, and one shared HTTP connection for AI calls.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Google's own window for "Connect Google Drive" (settings only, never in the keyboard).
    implementation("com.google.android.gms:play-services-auth:22.0.0")

    testImplementation("junit:junit:4.13.2")
    // The real JSON classes: the ones in the Android stubs do nothing in a PC test.
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
