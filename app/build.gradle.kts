import java.security.KeyStore
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// versionCode increases on every GitHub build -> new APK installs over the old one (no uninstall)
val vc = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
val appBase = System.getenv("APP_BASE") ?: "3.0"
val ksPass = System.getenv("KS_PASS")?.takeIf { it.isNotEmpty() } ?: "airhockey-ks-2026"

// fingerprint of our signing certificate; the app refuses to run if it is re-signed by someone else
fun certHash(): String = try {
    val ks = KeyStore.getInstance(file("../keystore/airhockey.jks"), ksPass.toCharArray())
    MessageDigest.getInstance("SHA-256").digest(ks.getCertificate("airhockey").encoded).joinToString("") { "%02x".format(it) }
} catch (e: Exception) {
    ""
}

android {
    namespace = "com.airhockey.game"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.airhockey.game"
        minSdk = 23
        targetSdk = 34
        versionCode = vc
        versionName = "$appBase.$vc"
        val ch = certHash()
        val rsa = (System.getenv("BAZAAR_RSA") ?: "").filter { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' }
        buildConfigField("String", "BAZAAR_RSA", "\"$rsa\"")
        buildConfigField("String", "CERT_A", "\"${ch.take(32)}\"")
        buildConfigField("String", "CERT_B", "\"${ch.drop(32)}\"")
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
    buildFeatures { buildConfig = true }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.activity:activity-ktx:1.8.2")
    implementation("com.github.cafebazaar.Poolakey:poolakey:2.2.0")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
}
