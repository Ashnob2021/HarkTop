plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val previewsDir = project.findProperty("dan.previews")?.toString().orEmpty()

android {
    namespace = "com.hark.dan"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.hark.dan.temp2"
        // The core and psiphon binaries are built for Android API 29.
        minSdk = 29
        targetSdk = 34
        versionCode = 30
        versionName = "2.0.0"
        ndk { abiFilters += "arm64-v8a" }
    }
    buildFeatures {
        buildConfig = true
        compose = true
    }
    // Compose compiler matching Kotlin 1.9.24.
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
    // lite: what ships as DAN since 1.3 (same id com.hark.dan): kill switch and one trace
    //       before Connected, but no periodic rechecks or restarts (DanVpnService.runLite).
    // full: the 1.2 session (kill switch, exit checks, core restarts), kept in the source, not released.
    flavorDimensions += "edition"
    productFlavors {
        create("full") {
            dimension = "edition"
            buildConfigField("boolean", "LITE", "false")
        }
        create("lite") {
            dimension = "edition"
            buildConfigField("boolean", "LITE", "true")
        }
    }
    // DAN Temp only: fixed debug keystore committed on this branch so updates install over Temp 2, never over DAN or the previous Temp.
    signingConfigs {
        create("tempDebug") {
            storeFile = file("keystore/temp-debug.p12")
            storePassword = "dantemp"
            keyAlias = "dantemp"
            keyPassword = "dantemp"
            storeType = "pkcs12"
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("tempDebug") }
        release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("tempDebug") }
    }
    // libaether.so / libpsiphon.so come from dan/fetch-core.sh (not committed).
    sourceSets["main"].jniLibs.srcDir("libs/jniLibs")
    packaging {
        // Install the "libraries" as real files in nativeLibraryDir so they can be executed.
        jniLibs { useLegacyPackaging = true }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    // Opt-in Robolectric screenshots of the Compose screens (src/previews): only with
    // -Pdan.previews=/abs/dir, so the normal build and CI neither compile them nor download Robolectric.
    if (previewsDir.isNotEmpty()) {
        sourceSets["test"].java.srcDir("src/previews/java")
        testOptions { unitTests.isIncludeAndroidResources = true }
    }
}

val coreBinaries = listOf("libs/jniLibs/arm64-v8a/libaether.so", "libs/jniLibs/arm64-v8a/libpsiphon.so", "libs/hev-socks5-tunnel.aar")
tasks.named("preBuild") {
    doFirst {
        val missing = coreBinaries.filter { !file(it).isFile }
        if (missing.isNotEmpty()) throw GradleException("DAN: missing $missing; run dan/fetch-core.sh first")
    }
}

dependencies {
    // hev-socks5-tunnel's own Android AAR (TUN -> SOCKS5), fetched by dan/fetch-core.sh.
    implementation(files("libs/hev-socks5-tunnel.aar"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.4")
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    if (previewsDir.isNotEmpty()) {
        // Screen previews only (gradle :dan:testFullDebugUnitTest -Pdan.previews=/abs/dir); never in the APK.
        testImplementation("org.robolectric:robolectric:4.18.1")
        testImplementation("androidx.test:core:1.6.1")
        testImplementation("androidx.compose.ui:ui-test-junit4")
        debugImplementation("androidx.compose.ui:ui-test-manifest")
    }
}

if (previewsDir.isNotEmpty()) {
    tasks.withType<Test>().configureEach { systemProperty("dan.previews", previewsDir) }
}
