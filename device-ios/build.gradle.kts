plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            api(project(":device-api"))
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}
