plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val previewsDir = project.findProperty("tq.previews")?.toString().orEmpty()

android {
    namespace = "com.hark.taghvim"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.hark.taghvim.mp"
        minSdk = 28
        targetSdk = 34
        versionCode = 13
        versionName = "1.0.12"
    }
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
    // Same signing key as the other apps (GitHub secrets, decoded by CI to app/release.p12).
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
        // Release is what ships: R8-shrunk (~2 MB) and much smoother than a debug Compose build.
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = if (hasKey) signingConfigs.getByName("fixed") else signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isIncludeAndroidResources = true }
    if (previewsDir.isNotEmpty()) sourceSets["test"].java.srcDir("src/previews/java")
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.1")
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    if (previewsDir.isNotEmpty()) {
        testImplementation("org.robolectric:robolectric:4.18.1")
        testImplementation("androidx.test:core:1.6.1")
        testImplementation("androidx.compose.ui:ui-test-junit4")
        debugImplementation("androidx.compose.ui:ui-test-manifest")
    }
}

if (previewsDir.isNotEmpty()) {
    tasks.withType<Test>().configureEach { systemProperty("tq.previews", previewsDir) }
}
