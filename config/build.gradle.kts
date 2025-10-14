plugins { alias(libs.plugins.agp.lib) }

val androidCompileSdkVersion = rootProject.extra["androidCompileSdkVersion"] as Int
val androidCompileSdkVersionMinor = rootProject.extra["androidCompileSdkVersionMinor"] as Int
val androidBuildToolsVersion = rootProject.extra["androidBuildToolsVersion"] as String
val androidMinSdkVersion = rootProject.extra["androidMinSdkVersion"] as Int
val androidSourceCompatibility = rootProject.extra["androidSourceCompatibility"] as JavaVersion
val androidTargetCompatibility = rootProject.extra["androidTargetCompatibility"] as JavaVersion

android {
    namespace = "u9521.mioBox.config"
    defaultConfig { minSdk = androidMinSdkVersion }
    compileSdk {
        version = release(androidCompileSdkVersion) { minorApiLevel = androidCompileSdkVersionMinor }
    }
    buildToolsVersion = androidBuildToolsVersion
    compileOptions {
        sourceCompatibility = androidSourceCompatibility
        targetCompatibility = androidTargetCompatibility
    }
}
