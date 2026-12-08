plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.hark.resolver"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.hark.resolver"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }
    // Same signing key as NetDoctor (GitHub secrets, decoded by CI to app/release.p12).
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
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    // SlipNet's noizdns/mobile Go client (dnstt + NoizDNS), built from resolver/go
    // by gomobile in CI (see resolver/go/build-aar.sh). Not committed.
    implementation(files("libs/noizdns.aar"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    // Tunnel details (key, SOCKS password) are stored with EncryptedSharedPreferences.
    implementation("androidx.security:security-crypto:1.0.0")
    testImplementation("junit:junit:4.13.2")
}
