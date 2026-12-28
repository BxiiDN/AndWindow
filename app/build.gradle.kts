plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "io.github.bxiidn.andwindow"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "io.github.bxiidn.andwindow"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Phones are arm64. "-PtestAbi=x86_64" adds the ABI of the desktop Android emulator.
        ndk { abiFilters += listOf("arm64-v8a") + listOfNotNull(findProperty("testAbi") as String?) }
    }

    // Release signing comes from the environment, never from the repository.
    val keystore = System.getenv("ANDWINDOW_KEYSTORE")
    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = file(keystore)
            storePassword = System.getenv("ANDWINDOW_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("ANDWINDOW_KEY_ALIAS") ?: "andwindow"
            keyPassword = System.getenv("ANDWINDOW_KEYSTORE_PASSWORD")
            enableV3Signing = true
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }
    packaging {
        // QEMU is an executable: it has to be a real file on disk, not a page range inside the APK.
        jniLibs { useLegacyPackaging = true; keepDebugSymbols += "**/libqemu-*.so" }
    }
    androidResources { noCompress += "fd" }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    testOptions { unitTests {
        isIncludeAndroidResources = true
        // Robolectric downloads Android itself, outside Gradle's repositories; see settings.gradle.kts.
        all {
            it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
            it.systemProperty("robolectric.dependency.repo.id", "central-mirror")
        }
    } }
    lint { warningsAsErrors = false; abortOnError = true; disable += listOf("GradleDependency", "AndroidGradlePluginVersion", "NewerVersionAvailable") }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

val requireNative = tasks.register("requireNative") {
    val lib = file("src/main/jniLibs/arm64-v8a/libqemu-system.so")
    val firmware = file("src/main/assets/firmware/code.fd")
    doLast {
        check(lib.exists()) { "QEMU is missing: run native/build.sh arm64-v8a first (see docs/BUILDING.md)" }
        check(firmware.exists()) { "Firmware is missing: run native/firmware/build.sh first (see docs/BUILDING.md)" }
    }
}
tasks.matching { it.name.startsWith("package") && it.name.endsWith("Release") }.configureEach { dependsOn(requireNative) }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.12.01")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("org.robolectric:robolectric:4.16")
}
