import dev.nucleusframework.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.nucleus)
}

kotlin {
    jvmToolchain(libs.versions.jvm.toolchain.get().toInt())
}

dependencies {
    implementation(project(":app"))
    implementation(project(":device-desktop"))
    implementation(compose.desktop.currentOs)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.nucleus.application)
    implementation(libs.slf4j.simple)
}

nucleus.application {
    mainClass = "dev.adamve.ynfo.desktop.MainKt"

    nativeDistributions {
        homepage = "https://github.com/AdamVe/ynfo"
        targetFormats(
            TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb, TargetFormat.Rpm,
            TargetFormat.AppImage, TargetFormat.Flatpak,
        )
        // Compose only links java.base+java.desktop by default; yubikit's
        // PCSC support lives in java.smartcardio and JNA pokes at sun.misc.
        modules("java.smartcardio", "jdk.unsupported")
        packageName = "ynfo"
        // Version comes from gradle/libs.versions.toml (ynfo-app).
        // Installers take the numeric base only: jpackage and rpm reject
        // semver qualifiers like "-dev.0", and macOS rejects a leading 0.
        packageVersion = libs.versions.ynfo.app.get().substringBefore("-")
        vendor = "adamve.dev"
        description = "Security key overview tool"
    }
}