plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
}

kotlin {
    androidLibrary {
        compileSdk {
            version = release(libs.versions.androidCompileSdk.get().toInt()) {
                minorApiLevel = libs.versions.androidCompileSdkMinor.get().toInt()
            }
        }
        namespace = "net.matsudamper.gptclient.feature.voice"
        minSdk = libs.versions.androidMinSdk.get().toInt()
    }

    jvm()

    sourceSets {
        val commonMain by getting {
            dependencies {
                implementation(projects.common)
                implementation(libs.concentus)
                api("org.jetbrains.kotlinx:kotlinx-coroutines-core:${libs.versions.coroutine.get()}")
            }
        }
        val androidMain by getting {
            dependencies {
                implementation(libs.androidxCoreKtx)
            }
        }
    }
}
