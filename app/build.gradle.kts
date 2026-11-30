@file:Suppress("UnstableApiUsage")

import com.android.build.api.variant.FilterConfiguration
import java.util.Properties

plugins {
    alias(libs.plugins.agp.app)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    id("kotlin-parcelize")
}

/**
 * Signing is optional. When `keystore/sign.properties` is absent or its keystore is missing, the
 * release variant falls back to the debug key and marks the APK filename with `_debugkey`.
 */
val signPropsFile = rootProject.layout.projectDirectory.file("keystore/sign.properties")
val signProps = providers.fileContents(signPropsFile).asText.orElse("").map { text ->
    Properties().apply { text.byteInputStream().use(::load) }
}

fun signingProperty(key: String): Provider<String> =
    providers.environmentVariable(key).orElse(signProps.map { it.getProperty(key) ?: "" })

val hasReleaseKeystore: Provider<Boolean> = signProps.map { props ->
    props.getProperty("keystoreFile")
        ?.takeIf { it.isNotBlank() }
        ?.let { rootProject.file(it).exists() } ?: false
}

val androidCompileSdkVersion = rootProject.extra["androidCompileSdkVersion"] as Int
val androidCompileSdkVersionMinor = rootProject.extra["androidCompileSdkVersionMinor"] as Int
val androidBuildToolsVersion = rootProject.extra["androidBuildToolsVersion"] as String
val androidMinSdkVersion = rootProject.extra["androidMinSdkVersion"] as Int
val androidTargetSdkVersion = rootProject.extra["androidTargetSdkVersion"] as Int
val androidSourceCompatibility = rootProject.extra["androidSourceCompatibility"] as JavaVersion
val androidTargetCompatibility = rootProject.extra["androidTargetCompatibility"] as JavaVersion
val appVersionCode = rootProject.extra["appVersionCode"] as Int
val appVersionName = rootProject.extra["appVersionName"] as String

android {
    namespace = "u9521.mioBox"

    defaultConfig {
        applicationId = "u9521.miobox"
        minSdk = androidMinSdkVersion
        targetSdk = androidTargetSdkVersion
        versionCode = appVersionCode
        versionName = appVersionName
    }

    // Only 64-bit targets; one APK per ABI (no universal APK).
    splits {
        abi {
            isEnable = true
            reset()
            include("x86_64", "arm64-v8a")
            isUniversalApk = false
        }
    }

    signingConfigs {
        create("release") {
            if (hasReleaseKeystore.get()) {
                storeFile = rootProject.file(signProps.get().getProperty("keystoreFile").orEmpty())
                storePassword = signingProperty("keystorePassword").get()
                keyAlias = signingProperty("keyAlias").get()
                keyPassword = signingProperty("keyPassword").get()
            } else {
                initWith(getByName("debug"))
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            optimization {
                enable = true
            }
            vcsInfo.include = false
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileSdk {
        version =
            release(androidCompileSdkVersion) {
                minorApiLevel = androidCompileSdkVersionMinor
            }
    }
    buildToolsVersion = androidBuildToolsVersion

    lint {
        abortOnError = true
        checkReleaseBuilds = false
    }

    compileOptions {
        sourceCompatibility = androidSourceCompatibility
        targetCompatibility = androidTargetCompatibility
    }
}

dependencies {
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.splashscreen)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.animation.graphics)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.navigation3.ui)

    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)

    implementation(libs.kotlinx.coroutines.core)

    implementation(libs.haze)
    implementation(libs.haze.blur)
    implementation(libs.material.kolor)
    implementation(libs.markdown.renderer)
    implementation(libs.markdown.renderer.m3)
    implementation(libs.appiconloader)

    implementation(project(":config"))
    implementation(project(":hook"))
    implementation(libs.libxposed.service)
    // libxposed API is compileOnly (provided by the framework at runtime). Declared on the APK
    // module too so R8's library classpath can resolve XposedModule / XposedInterface — the official
    // keep rule `* extends io.github.libxposed.api.XposedModule` only matches when resolvable here.
    compileOnly(libs.libxposed.api)
    implementation(libs.dexkit)
}

androidComponents {
    onVariants { variant ->
        if (variant.buildType == "release") {
            val marker = hasReleaseKeystore.map { if (it) "" else "_debugkey" }
            val safeVersionName = appVersionName.replace('/', '-')
            variant.outputs.forEach { output ->
                val abi = output.filters
                    .find { it.filterType == FilterConfiguration.FilterType.ABI }
                    ?.identifier
                output.outputFileName.set(
                    marker.map { tail ->
                        val arch = abi ?: "universal"
                        "MIOBox_${safeVersionName}_${appVersionCode}$tail-$arch.apk"
                    },
                )
            }
        }
    }
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
        )
    }
}
