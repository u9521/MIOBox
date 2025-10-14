package u9521.mioBox.hook.base

import android.annotation.SuppressLint
import android.content.Context
import android.os.Binder
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import u9521.mioBox.config.i18n.HookStrings

/** Displays host-process Toasts and resolves host display labels across app and system_server. */
internal object HostToast {
    private const val SYSTEM_SERVER_PKG = "android"

    fun show(
        pkg: String,
        text: String,
        duration: Int = Toast.LENGTH_SHORT,
        logScope: String = "runtime",
        failureEvent: String = "toast_failed",
        classLoader: ClassLoader? = null,
    ) {
        runCatching {
            val ctx = resolveContext(pkg)
            if (ctx == null) {
                HookLog.w(logScope, "$failureEvent pkg=$pkg reason=context_unavailable")
                return
            }
            val handler = resolveHandler(pkg, classLoader)
            if (handler == null) {
                HookLog.w(logScope, "$failureEvent pkg=$pkg reason=handler_unavailable")
                return
            }
            if (Looper.myLooper() == handler.looper) {
                showToast(pkg, ctx, text, duration)
            } else {
                val posted = handler.post {
                    runCatching { showToast(pkg, ctx, text, duration) }
                        .onFailure { HookLog.w(logScope, "$failureEvent pkg=$pkg", it) }
                }
                if (!posted) {
                    HookLog.w(logScope, "$failureEvent pkg=$pkg reason=post_rejected")
                }
            }
        }.onFailure {
            HookLog.w(logScope, "$failureEvent pkg=$pkg", it)
        }
    }

    fun resolveHostLabel(pkg: String): String {
        if (pkg == SYSTEM_SERVER_PKG) return HookStrings.get(HookStrings.Id.RESTART_HOST_DEVICE_NAME)
        return runCatching {
            val ctx = resolveContext(pkg) ?: return@runCatching pkg
            val pm = ctx.packageManager ?: return@runCatching pkg
            val ai = ctx.applicationInfo ?: pm.getApplicationInfo(pkg, 0)
            // Skip loadLabel without a manifest label; PackageItemInfo falls back to class name (e.g. SystemUIApplication).
            if (ai.labelRes == 0 && ai.nonLocalizedLabel == null) return@runCatching pkg
            ai.loadLabel(pm).toString().trim().takeIf { it.isNotEmpty() } ?: pkg
        }.getOrDefault(pkg)
    }

    private fun showToast(pkg: String, ctx: Context, text: String, duration: Int) {
        if (pkg == SYSTEM_SERVER_PKG) {
            // Clear caller identity so NotificationManagerService accepts system_server's Toast.
            val token = Binder.clearCallingIdentity()
            try {
                Toast.makeText(ctx, text, duration).show()
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        } else {
            Toast.makeText(ctx, text, duration).show()
        }
    }

    @SuppressLint("PrivateApi")
    private fun resolveContext(pkg: String): Context? {
        val activityThreadClass = Class.forName("android.app.ActivityThread")
        return if (pkg == SYSTEM_SERVER_PKG) {
            val at = activityThreadClass.getMethod("currentActivityThread").invoke(null) ?: return null
            activityThreadClass.getMethod("getSystemUiContext").invoke(at) as? Context
        } else {
            activityThreadClass.getMethod("currentApplication").invoke(null) as? Context
        }
    }

    @SuppressLint("PrivateApi")
    private fun resolveHandler(pkg: String, classLoader: ClassLoader?): Handler? {
        if (pkg == SYSTEM_SERVER_PKG) {
            val uiHandler = runCatching {
                val loaders = listOfNotNull(
                    classLoader,
                    Looper.getMainLooper()?.thread?.contextClassLoader,
                    Thread.currentThread().contextClassLoader,
                ).distinct()
                val uiThreadClass = loaders.firstNotNullOfOrNull { loader ->
                    runCatching { Class.forName("com.android.server.UiThread", false, loader) }.getOrNull()
                } ?: runCatching { Class.forName("com.android.server.UiThread") }.getOrNull()
                uiThreadClass?.getMethod("getHandler")?.invoke(null) as? Handler
            }.getOrNull()
            if (uiHandler != null) return uiHandler
        }
        return Looper.getMainLooper()?.let(::Handler)
    }
}
