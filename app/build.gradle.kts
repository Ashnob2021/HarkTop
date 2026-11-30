plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.hark.netdoctor"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.hark.netdoctor"
        minSdk = 24
        targetSdk = 34
        versionCode = 7
        versionName = "1.5.1"
    }
    // Signing key comes from GitHub secrets (KEYSTORE_B64, KEYSTORE_PASSWORD), decoded by CI to app/release.p12.
    val ksFile = file("release.p12")
    val ksPass = System.getenv("KEYSTORE_PASSWORD")
    val hasKey = ksFile.exists() && !ksPass.isNullOrEmpty()
    signingConfigs {
        create("fixed") {
            storeFile = ksFile
            storePassword = ksPass
            keyAlias = "netdoctor"
            keyPassword = ksPass
            storeType = "pkcs12"
        }
    }
    buildTypes {
        debug { if (hasKey) signingConfig = signingConfigs.getByName("fixed") }
        release { isMinifyEnabled = false; if (hasKey) signingConfig = signingConfigs.getByName("fixed") }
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
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
