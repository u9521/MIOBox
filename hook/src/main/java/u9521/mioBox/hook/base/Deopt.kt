package u9521.mioBox.hook.base

import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable

/** Deoptimization helpers for target methods and classes. */
object Deopt {
    fun method(module: XposedInterface, cl: ClassLoader, className: String, methodName: String) {
        methods(module, cl, className, methodName)
    }

    fun methods(module: XposedInterface, cl: ClassLoader, className: String, vararg names: String) {
        val c = runCatching { Class.forName(className, false, cl) }
            .onFailure { HookLog.w("deopt", "deopt_failed target=$className#${names.joinToString(",")}", it) }
            .getOrNull() ?: return
        var count = 0
        names.forEach { n ->
            val matched = c.declaredMethods.filter { it.name == n }
            if (matched.isEmpty()) {
                HookLog.w("deopt", "deopt_failed target=$className#$n reason=not_found")
            } else {
                count += deoptMembers(module, className, matched) { n }
            }
        }
        if (count > 0) HookLog.d("deopt", "deopt_ok target=$className count=$count")
    }

    /** Deoptimizes every method and constructor declared by [classNames]. */
    fun all(module: XposedInterface, cl: ClassLoader, vararg classNames: String) {
        classNames.forEach { name ->
            val c = runCatching { Class.forName(name, false, cl) }
                .onFailure { HookLog.w("deopt", "deopt_failed target=$name#<all>", it) }
                .getOrNull() ?: return@forEach
            val count = deoptMembers(module, name, c.declaredMethods.asIterable()) { it.name } +
                deoptMembers(module, name, c.declaredConstructors.asIterable()) { "<init>" }
            HookLog.d("deopt", "deopt_ok target=$name count=$count")
        }
    }

    private inline fun <T : Executable> deoptMembers(
        module: XposedInterface,
        className: String,
        members: Iterable<T>,
        memberName: (T) -> String,
    ): Int {
        var count = 0
        members.forEach { member ->
            runCatching {
                module.deoptimize(member)
                count++
            }.onFailure {
                HookLog.w("deopt", "deopt_failed target=$className#${memberName(member)}", it)
            }
        }
        return count
    }
}
