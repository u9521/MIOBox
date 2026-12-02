plugins {
    alias(libs.plugins.agp.lib)
}

val androidCompileSdkVersion = rootProject.extra["androidCompileSdkVersion"] as Int
val androidCompileSdkVersionMinor = rootProject.extra["androidCompileSdkVersionMinor"] as Int
val androidBuildToolsVersion = rootProject.extra["androidBuildToolsVersion"] as String
val androidMinSdkVersion = rootProject.extra["androidMinSdkVersion"] as Int
val androidSourceCompatibility = rootProject.extra["androidSourceCompatibility"] as JavaVersion
val androidTargetCompatibility = rootProject.extra["androidTargetCompatibility"] as JavaVersion

android {
    namespace = "u9521.mioBox.hook"
    defaultConfig { minSdk = androidMinSdkVersion }
    compileSdk {
        version = release(androidCompileSdkVersion) { minorApiLevel = androidCompileSdkVersionMinor }
    }
    buildToolsVersion = androidBuildToolsVersion
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = androidSourceCompatibility
        targetCompatibility = androidTargetCompatibility
    }
}

dependencies {
    compileOnly(libs.libxposed.api)
    implementation(project(":config"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.dexkit)
    implementation(libs.material.kolor)
}
