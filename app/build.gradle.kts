plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// versionCode increases on every GitHub build -> new APK installs over the old one (no uninstall)
val vc = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
val appBase = System.getenv("APP_BASE") ?: "1.3"
val ksPass = System.getenv("KS_PASS") ?: "airhockey-ks-2026"

android {
    namespace = "com.airhockey.game"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.airhockey.game"
        minSdk = 23
        targetSdk = 34
        versionCode = vc
        versionName = "$appBase.$vc"
    }
    signingConfigs {
        create("release") {
            // SAME key every build => updates install over the old version
            storeFile = file("../keystore/airhockey.jks")
            storePassword = ksPass
            keyAlias = "airhockey"
            keyPassword = ksPass
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
}
