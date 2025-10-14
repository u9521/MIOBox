package u9521.mioBox.foundation.system

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

/** How a scope is restarted: the normal force-stop plus the two system-level special cases. */
enum class RestartKind { Reboot, PkillSystemUi, ForceStop }

/**
 * A resolved restart for one scope page.
 *
 * @property scopeId config scope id; `android` and `systemui` are the special cases.
 * @property title the scope's display title, used for the confirm dialog and the snackbar.
 * @property kind which command [ScopeRestarter.restart] runs.
 * @property packageNames packages to force-stop for [RestartKind.ForceStop]; empty otherwise.
 */
data class RestartTarget(
    val scopeId: String,
    val title: String,
    val kind: RestartKind,
    val packageNames: List<String> = emptyList(),
)

/** Outcome of a restart attempt. */
sealed interface RestartResult {
    /** Every command ran and succeeded. */
    object Success : RestartResult

    /** None of the target packages is installed, so there is nothing to force-stop. */
    object NotInstalled : RestartResult

    /** `su` could not be launched or the root request was denied. */
    object NoRoot : RestartResult

    /** `su` ran but a command timed out or reported an error; [detail] is its raw output. */
    data class Failed(val detail: String = "") : RestartResult
}

/**
 * Restarts one configuration scope, so LSPosed re-injects on the next launch.
 *
 * The scope's packages are the normal target: each is force-stopped in turn after `pm path` proved
 * it exists. Two scopes cannot be restarted that way: `android` is system_server, so it takes a full
 * `reboot`; `systemui` loses the wallpaper when force-stopped, so it is killed with a plain `pkill`
 * (SIGTERM) and left to respawn.
 *
 * `am force-stop` exits 0 and prints nothing even for a package that is not installed, so every
 * package is checked with `pm path` first. Any command output is scanned for the usual root-denied
 * and `am` error markers so the user gets a reason instead of a false "stopped".
 */
object ScopeRestarter {

    private const val SYSTEMUI_PACKAGE = "com.android.systemui"
    private const val TIMEOUT_MILLIS = 10_000L

    /** Resolves the restart for a scope, or `null` when it has nothing to restart. */
    fun resolve(
        scopeId: String,
        title: String,
        packageName: String,
        packageNames: List<String> = emptyList(),
    ): RestartTarget? = when (scopeId) {
        "android" -> RestartTarget(scopeId, title, RestartKind.Reboot)
        "systemui" -> RestartTarget(scopeId, title, RestartKind.PkillSystemUi)
        else -> {
            val packages = packageNames.ifEmpty {
                if (packageName.isNotEmpty()) listOf(packageName) else emptyList()
            }
            if (packages.isEmpty()) null
            else RestartTarget(scopeId, title, RestartKind.ForceStop, packages)
        }
    }

    /** Runs [target]'s command(s) off the main thread and reports the outcome. */
    suspend fun restart(target: RestartTarget): RestartResult = withContext(Dispatchers.IO) {
        when (target.kind) {
            RestartKind.Reboot -> runReboot()
            RestartKind.PkillSystemUi -> runKill(SYSTEMUI_PACKAGE, "pkill -f $SYSTEMUI_PACKAGE")
            RestartKind.ForceStop -> runForceStop(target.packageNames)
        }
    }

    /** Reboots the device: prefer `svc power reboot`, fall back to `/system/bin/reboot`. */
    private suspend fun runReboot(): RestartResult {
        when (val first = exec("/system/bin/svc power reboot")) {
            Exec.Timeout -> return RestartResult.Failed("timeout")
            Exec.Fail -> return RestartResult.NoRoot
            is Exec.Ok -> when (interpret(first)) {
                RestartResult.Success -> return RestartResult.Success
                RestartResult.NoRoot -> return RestartResult.NoRoot
                else -> Unit // not available / errored: fall back to /system/bin/reboot
            }
        }
        return when (val second = exec("/system/bin/reboot")) {
            Exec.Timeout -> RestartResult.Failed("timeout")
            Exec.Fail -> RestartResult.NoRoot
            is Exec.Ok -> interpret(second)
        }
    }

    private suspend fun runKill(pkg: String, command: String): RestartResult {
        when (val check = exec("pm path $pkg")) {
            Exec.Timeout -> return RestartResult.Failed("timeout")
            Exec.Fail -> return RestartResult.NoRoot
            is Exec.Ok -> when {
                isDenied(check.output) -> return RestartResult.NoRoot
                !check.output.contains("package:") -> return RestartResult.NotInstalled
            }
        }
        return when (val r = exec(command)) {
            Exec.Timeout -> RestartResult.Failed("timeout")
            Exec.Fail -> RestartResult.NoRoot
            is Exec.Ok -> interpret(r)
        }
    }

    /** Force-stops every installed package of the scope in turn; reports the worst outcome seen. */
    private suspend fun runForceStop(packages: List<String>): RestartResult {
        val installed = mutableListOf<String>()
        for (pkg in packages) {
            when (val check = exec("pm path $pkg")) {
                Exec.Timeout -> return RestartResult.Failed("timeout")
                Exec.Fail -> return RestartResult.NoRoot
                is Exec.Ok -> when {
                    isDenied(check.output) -> return RestartResult.NoRoot
                    check.output.contains("package:") -> installed.add(pkg)
                }
            }
        }
        if (installed.isEmpty()) return RestartResult.NotInstalled

        var failure: RestartResult.Failed? = null
        for (pkg in installed) {
            when (val r = exec("am force-stop $pkg")) {
                Exec.Timeout -> return RestartResult.Failed("timeout")
                Exec.Fail -> return RestartResult.NoRoot
                is Exec.Ok -> {
                    when (val outcome = interpret(r)) {
                        RestartResult.NoRoot -> return RestartResult.NoRoot
                        is RestartResult.Failed -> if (failure == null) failure = outcome
                        else -> Unit
                    }
                }
            }
        }
        return failure ?: RestartResult.Success
    }

    /** Turns an executed `su` shell result into a [RestartResult] from its exit code and output. */
    private fun interpret(result: Exec.Ok): RestartResult = when {
        isDenied(result.output) -> RestartResult.NoRoot
        result.code != 0 -> RestartResult.Failed(result.output)
        hasFailure(result.output) -> RestartResult.Failed(result.output)
        else -> RestartResult.Success
    }

    private fun isDenied(output: String): Boolean {
        val text = output.lowercase()
        return "permission denied" in text ||
            "permission denial" in text ||
            "requires android.permission" in text ||
            "operation not permitted" in text ||
            "not allowed" in text ||
            "rejected" in text ||
            ("denied" in text && "su" in text)
    }

    private fun hasFailure(output: String): Boolean {
        val text = output.lowercase()
        return "error" in text ||
            "exception" in text ||
            "unknown package" in text ||
            "not found" in text ||
            "does not exist" in text
    }

    private sealed interface Exec {
        data class Ok(val code: Int, val output: String) : Exec
        object Fail : Exec // su could not be launched at all (no binary / not permitted to exec)
        object Timeout : Exec
    }

    private suspend fun exec(command: String): Exec {
        var process: Process? = null
        val result = withTimeoutOrNull(TIMEOUT_MILLIS.milliseconds) {
            try {
                val p = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
                process = p
                p.outputStream.close()
                val output = p.inputStream.bufferedReader().use { it.readText() }.trim()
                Exec.Ok(p.waitFor(), output)
            } catch (_: Throwable) {
                Exec.Fail
            }
        }
        if (result == null) {
            process?.destroyForcibly()
            return Exec.Timeout
        }
        return result
    }
}
