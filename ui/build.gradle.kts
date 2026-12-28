plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.jetbrainsCompose)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    androidLibrary {
        compileSdk {
            version = release(libs.versions.androidCompileSdk.get().toInt()) {
                minorApiLevel = libs.versions.androidCompileSdkMinor.get().toInt()
            }
        }
        namespace = "net.matsudamper.gptclient.ui"
        minSdk = libs.versions.androidMinSdk.get().toInt()
    }

    jvm()

    sourceSets {
        val commonMain by getting {
            dependencies {
                implementation(compose.runtime)
                implementation(compose.ui)
                implementation(compose.uiUtil)
                implementation(libs.composeMaterial3)
                implementation(libs.composeMaterialIconsExtended)
                implementation(compose.foundation)
                implementation(libs.composeIcons)
                implementation(libs.navigation3Ui)
                implementation(libs.kotlinxSerializationJson)
                implementation(libs.coil3Compose)
                implementation(libs.coil3NetworkOkHttp)
                implementation(libs.zoomable)
            }
        }
        val androidMain by getting {
            dependencies {
                implementation(libs.jetbrainsComposeUiToolingPreview)
            }
        }
    }
}
