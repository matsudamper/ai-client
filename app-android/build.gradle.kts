plugins {
    id("com.android.application")
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.jetbrainsCompose)
    alias(libs.plugins.paparazzi)
}

android {
    namespace = "net.matsudamper.gptclient.app"
    compileSdk {
        version = release(libs.versions.androidCompileSdk.get().toInt()) {
            minorApiLevel = libs.versions.androidCompileSdkMinor.get().toInt()
        }
    }

    signingConfigs {
        val isCI = System.getenv("CI")?.toBoolean() == true
        val debugKeystoreFile = System.getenv("DEBUG_KEYSTORE_FILE")

        if (isCI && debugKeystoreFile != null) {
            create("ci") {
                storeFile = rootProject.file(debugKeystoreFile)
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        debug {
            val isCI = System.getenv("CI")?.toBoolean() == true
            if (isCI) {
                signingConfig = signingConfigs.getByName("ci")
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            val isCI = System.getenv("CI")?.toBoolean() == true
            if (isCI) {
                signingConfig = signingConfigs.getByName("ci")
            }
        }
    }

    defaultConfig {
        applicationId = "net.matsudamper.gptclient"
        minSdk = libs.versions.androidMinSdk.get().toInt()
        targetSdk = libs.versions.androidTargetSdk.get().toInt()
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // PR の配布 APK は CI_ABI_FILTER で ABI を絞り、容量を減らす
        val ciAbiFilters = System.getenv("CI_ABI_FILTER")
            .orEmpty()
            .split(",")
            .map { abi -> abi.trim() }
            .filter { abi -> abi.isNotEmpty() }
        if (ciAbiFilters.isNotEmpty()) {
            ndk {
                abiFilters += ciAbiFilters
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        val isPaparazziRequested =
            gradle.startParameter.taskNames.any { taskName ->
                taskName.contains("Paparazzi", ignoreCase = true)
            }
        unitTests.all { test ->
            test.useJUnit {
                if (isPaparazziRequested) {
                    includeCategories("net.matsudamper.gptclient.app.PaparazziTestCategory")
                } else {
                    excludeCategories("net.matsudamper.gptclient.app.PaparazziTestCategory")
                }
            }
        }
    }
}

dependencies {
    implementation(project(":"))

    implementation(libs.androidxCoreKtx)
    implementation(libs.androidxWorkRuntime)
    implementation(libs.androidActivityActivityCompose)
    implementation(libs.koinAndroid)
    implementation(libs.composeMaterial3)
    implementation(compose.ui)
    implementation(compose.runtime)
    implementation(libs.androidxComposeUiToolingPreview)
    debugImplementation(compose.uiTooling)

    testImplementation(libs.paparazzi)
    testImplementation(libs.androidxTestCoreKtx)
    testImplementation(libs.composablePreviewScannerAndroid)
//    testImplementation(files(rootProject.file("ui/build/classes/kotlin/android/main")))
}
