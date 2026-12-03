plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.android.kmp.library)
}

kotlin {
    jvm()
    iosArm64()
    iosSimulatorArm64()

    android {
        namespace = "dev.adamve.ynfo.app"
        compileSdk {
            version = release(libs.versions.compile.sdk.base.get().toInt()) {
                minorApiLevel = libs.versions.compile.sdk.minor.get().toInt()
            }
        }
        minSdk = libs.versions.min.sdk.get().toInt()
        withHostTest {}
    }

    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach { target ->
        target.binaries.framework {
            baseName = "YnfoKit"
            isStatic = true
            export(project(":device-api"))
            export(project(":domain"))
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.ui)

            api(project(":domain"))
            api(project(":device-api"))

            implementation(libs.koin.core)
            implementation(libs.koin.compose)
            implementation(libs.koin.compose.viewmodel)
            implementation(libs.jetbrains.lifecycle.viewmodel)
            implementation(libs.okio)
            implementation(libs.tomlkt)
            implementation(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.okio.fakefilesystem)
        }
        jvmMain.dependencies {
            implementation(project(":device-desktop"))
        }
        androidMain.dependencies {
            implementation(project(":device-android"))
        }
        iosMain.dependencies {
            implementation(project(":device-ios"))
        }
    }
}
