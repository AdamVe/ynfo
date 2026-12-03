plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
}

kotlin {
    jvm()
    iosArm64()
    iosSimulatorArm64()

    android {
        namespace = "dev.adamve.ynfo.device.api"
        compileSdk {
            version = release(libs.versions.compile.sdk.base.get().toInt()) {
                minorApiLevel = libs.versions.compile.sdk.minor.get().toInt()
            }
        }
        minSdk = libs.versions.min.sdk.get().toInt()
        withHostTest {}
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":domain"))
            api(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}
