plugins {
    alias(libs.plugins.agp.app) apply false
    alias(libs.plugins.kotlin) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.agp.lib) apply false
}

extra["androidMinSdkVersion"] = 32
extra["androidTargetSdkVersion"] = 37
extra["androidCompileSdkVersion"] = 37
extra["androidCompileSdkVersionMinor"] = 1
extra["androidBuildToolsVersion"] = "37.0.0"
extra["androidSourceCompatibility"] = JavaVersion.VERSION_21
extra["androidTargetCompatibility"] = JavaVersion.VERSION_21

/**
 * dynamic versioning from Git history. Requires a non-shallow clone (`fetch-depth: 0`)
 * so `versionCode` stays monotonic across CI builds.
 */
fun gitOutput(vararg args: String): Provider<String> =
    providers.exec { commandLine("git", *args) }.standardOutput.asText.map { it.trim() }

val gitIsShallow = gitOutput("rev-parse", "--is-shallow-repository").map { it.toBooleanStrict() }
val gitCommitCount = gitOutput("rev-list", "--count", "HEAD").map { it.toInt() }
val gitDescribe = gitOutput("describe", "--tags", "--always")

extra["appVersionCode"] = gitIsShallow.zip(gitCommitCount) { shallow, count ->
    check(!shallow) {
        "Shallow Git repository detected; fetch full history (e.g. fetch-depth: 0) for versionCode."
    }
    count
}.get()
extra["appVersionName"] = gitDescribe.get()
