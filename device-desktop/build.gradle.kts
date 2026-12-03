plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(libs.versions.jvm.toolchain.get().toInt())
}

dependencies {
    api(project(":device-jvm"))
    api(libs.yubikit.desktop)
    implementation(libs.yubikit.support)
}
