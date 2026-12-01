package u9521.mioBox.foundation.dexkit

import android.content.Context
import android.util.Log
import org.luckypray.dexkit.DexKitBridge
import u9521.mioBox.R
import u9521.mioBox.config.deobfuscation.DexCrc
import u9521.mioBox.config.deobfuscation.DexTable
import u9521.mioBox.config.deobfuscation.PkgVersion
import u9521.mioBox.hook.dex.DexQueryRegistry

/** Runs DexKit against a target APK (in the module app process) to build a [DexTable]. */
object DexGenerator {
    private const val TAG = "DexGenerator"

    sealed interface GenerateResult {
        data class Success(val table: DexTable) : GenerateResult
        data class Failure(val reason: String, val cause: Throwable? = null) : GenerateResult
    }

    fun generate(context: Context, pkg: String): GenerateResult {
        val scope = DexQueryRegistry.scopeOf(pkg) ?: return GenerateResult.Failure(
            context.getString(R.string.dex_err_unknown_scope_pkg, pkg),
        )
        val spec = scope.toSpec()
        var bridge: DexKitBridge? = null
        return try {
            val ai = context.packageManager.getApplicationInfo(pkg, 0)
            val crc = DexCrc.read(ai.sourceDir)
                ?: return GenerateResult.Failure(context.getString(R.string.dex_err_read_apk))
            val ver = runCatching {
                val pi = context.packageManager.getPackageInfo(pkg, 0)
                PkgVersion(pi.versionName ?: "", pi.longVersionCode, pi.lastUpdateTime)
            }.getOrDefault(PkgVersion("", 0, 0))
            System.loadLibrary("dexkit")
            bridge = DexKitBridge.create(ai.sourceDir)
            val q = scope.execute(bridge) { node, t ->
                Log.w(TAG, "query_failed pkg=$pkg node=${node.id}", t)
            }
            if (q.keys != spec.queryIds) {
                return GenerateResult.Failure(
                    context.getString(
                        R.string.dex_err_incomplete_queries,
                        spec.queryIds.toString(),
                        q.keys.toString(),
                    ),
                )
            }
            GenerateResult.Success(DexTable(DexTable.FORMAT_VERSION, spec.schemaVersion, pkg, ver, crc, q))
        } catch (t: Throwable) {
            Log.e(TAG, "generate failed pkg=$pkg", t)
            GenerateResult.Failure(t.message ?: t.javaClass.simpleName, t)
        } finally {
            runCatching { bridge?.close() }
        }
    }
}
