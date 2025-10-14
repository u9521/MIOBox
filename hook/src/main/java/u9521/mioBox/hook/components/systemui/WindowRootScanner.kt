package u9521.mioBox.hook.components.systemui

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog

internal fun postOrRunOnMain(handler: Handler, block: () -> Unit) {
    if (Looper.myLooper() == Looper.getMainLooper()) {
        block()
    } else {
        handler.post(block)
    }
}

@SuppressLint("PrivateApi", "DiscouragedPrivateApi")
internal fun scanWindowRoots(
    scope: String,
    cl: ClassLoader,
    targetClassNames: Set<String>,
    onMatch: (className: String, view: View) -> Unit,
) {
    val targets = targetClassNames.mapNotNull { name ->
        HookHelpers.clazz(cl, name)?.let { name to it }
    }
    if (targets.isEmpty()) return

    runCatching {
        val wmgClass = Class.forName("android.view.WindowManagerGlobal")
        val instance = wmgClass.getMethod("getInstance").invoke(null)
        val roots = (wmgClass.getDeclaredField("mRoots").apply { isAccessible = true }.get(instance)
            as? Iterable<*>)?.toList() ?: return@runCatching
        for (root in roots) {
            val rootView = HookHelpers.getField(root, "mView") as? View ?: continue
            walkViewTree(rootView, targets, onMatch)
        }
    }.onFailure { HookLog.w(scope, "scan_window_roots_failed", it) }
}

private fun walkViewTree(
    view: View,
    targets: List<Pair<String, Class<*>>>,
    onMatch: (className: String, view: View) -> Unit,
) {
    for ((name, cls) in targets) {
        if (cls.isInstance(view)) {
            onMatch(name, view)
        }
    }
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            val child = view.getChildAt(i) ?: continue
            walkViewTree(child, targets, onMatch)
        }
    }
}
