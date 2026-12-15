plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.hark.danscanner"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.hark.danscanner"
        // The core binary is built for Android API 29.
        minSdk = 29
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
        ndk { abiFilters += "arm64-v8a" }
    }
    // Same signing key as NetDoctor and DAN (GitHub secrets, decoded by CI to app/release.p12).
    val ksFile = rootProject.file("app/release.p12")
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
    // The core comes from dan/fetch-core.sh (not committed); the scanner ships libaether.so only.
    sourceSets["main"].jniLibs.srcDir("../dan/libs/jniLibs")
    packaging {
        // Installed as a real file in nativeLibraryDir so it can be executed.
        jniLibs { useLegacyPackaging = true; excludes += "**/libpsiphon.so" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

tasks.named("preBuild") {
    doFirst {
        if (!rootProject.file("dan/libs/jniLibs/arm64-v8a/libaether.so").isFile) {
            throw GradleException("DAN Scanner: missing libaether.so; run dan/fetch-core.sh first")
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    testImplementation("junit:junit:4.13.2")
}
