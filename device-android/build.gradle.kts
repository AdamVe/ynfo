plugins {
    alias(libs.plugins.android.library)
}

kotlin {
    jvmToolchain(libs.versions.jvm.toolchain.get().toInt())
}

android {
    namespace = "dev.adamve.ynfo.device.android"
    compileSdk = libs.versions.compile.sdk.base.get().toInt()
    compileSdkMinor = libs.versions.compile.sdk.minor.get().toInt()
    defaultConfig {
        minSdk = libs.versions.min.sdk.get().toInt()
    }
}

dependencies {
    api(project(":device-api"))
    api(project(":device-jvm"))
    implementation(libs.yubikit.android)
    implementation(libs.kotlinx.coroutines.core)
}
