package u9521.mioBox.hook.base

import android.util.Log
import io.github.libxposed.api.XposedInterface
import u9521.mioBox.hook.BuildConfig

/** Scoped logging shim over [XposedInterface.log] with [Log] fallback. */
object HookLog {
    private const val TAG = "MIOBox"

    @Volatile
    private var boundModule: XposedInterface? = null

    @Volatile
    var debug: Boolean = false

    fun bind(module: XposedInterface) {
        boundModule = module
    }

    fun updateDebug(fromPref: Boolean) {
        debug = BuildConfig.DEBUG || fromPref
    }

    fun d(scope: String, msg: String) {
        if (debug) emit(Log.DEBUG, tag(scope), msg)
    }

    fun i(scope: String, msg: String) {
        emit(Log.INFO, tag(scope), msg)
    }

    fun w(scope: String, msg: String, t: Throwable? = null) {
        emit(Log.WARN, tag(scope), msg, t)
    }

    fun e(scope: String, msg: String, t: Throwable? = null) {
        emit(Log.ERROR, tag(scope), msg, t)
    }

    private fun tag(scope: String): String = "$TAG/$scope"

    private fun emit(priority: Int, tag: String, msg: String, t: Throwable? = null) {
        val target = boundModule
        if (target != null) {
            if (t != null) target.log(priority, tag, msg, t) else target.log(priority, tag, msg)
            return
        }
        when (priority) {
            Log.DEBUG -> if (t != null) Log.d(tag, msg, t) else Log.d(tag, msg)
            Log.INFO -> if (t != null) Log.i(tag, msg, t) else Log.i(tag, msg)
            Log.WARN -> if (t != null) Log.w(tag, msg, t) else Log.w(tag, msg)
            else -> if (t != null) Log.e(tag, msg, t) else Log.e(tag, msg)
        }
    }
}
