plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(libs.versions.jvm.toolchain.get().toInt())
}

dependencies {
    api(project(":device-api"))
    implementation(libs.yubikit.core)
    implementation(libs.yubikit.management)
    implementation(libs.yubikit.oath)
    implementation(libs.yubikit.openpgp)
    implementation(libs.yubikit.piv)
    implementation(libs.yubikit.fido)
    implementation(libs.yubikit.support)
    implementation(libs.yubikit.yubiotp)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.core)
}
