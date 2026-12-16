plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val previewsDir = project.findProperty("dan.previews")?.toString().orEmpty()

android {
    namespace = "com.hark.dan"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.hark.dan"
        // The core and psiphon binaries are built for Android API 29.
        minSdk = 29
        targetSdk = 34
        versionCode = 25
        versionName = "1.4.1"
        ndk { abiFilters += "arm64-v8a" }
    }
    buildFeatures { buildConfig = true }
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
    // Opt-in Robolectric screen previews (src/previews): only with -Pdan.previews=/abs/dir, so the
    // normal build and CI neither compile them nor download Robolectric.
    if (previewsDir.isNotEmpty()) {
        sourceSets["test"].java.srcDir("src/previews/java")
        testOptions { unitTests.isIncludeAndroidResources = true }
    }
}

val coreBinaries = listOf("libs/jniLibs/arm64-v8a/libaether.so", "libs/jniLibs/arm64-v8a/libpsiphon.so", "libs/hev-socks5-tunnel.aar", "libs/libv2ray.aar")
tasks.named("preBuild") {
    doFirst {
        val missing = coreBinaries.filter { !file(it).isFile }
        if (missing.isNotEmpty()) throw GradleException("DAN: missing $missing; run dan/fetch-core.sh first")
    }
}

dependencies {
    // hev-socks5-tunnel's own Android AAR (TUN -> SOCKS5), fetched by dan/fetch-core.sh.
    implementation(files("libs/hev-socks5-tunnel.aar"))
    // Patterniha Xray-core (Decoy222) via AndroidLibXrayLite, built in CI.
    implementation(files("libs/libv2ray.aar"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    testImplementation("junit:junit:4.13.2")
    if (previewsDir.isNotEmpty()) {
        // Screen previews only (gradle :dan:testFullDebugUnitTest -Pdan.previews=/abs/dir); never in the APK.
        testImplementation("org.robolectric:robolectric:4.18.1")
        testImplementation("androidx.test:core:1.6.1")
    }
}

if (previewsDir.isNotEmpty()) {
    tasks.withType<Test>().configureEach { systemProperty("dan.previews", previewsDir) }
}
