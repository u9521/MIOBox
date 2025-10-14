package u9521.mioBox.hook.base

import java.lang.reflect.Field
import java.lang.reflect.Method

/** Small reflection helpers shared by feature hooks. */
object HookHelpers {
    fun clazz(cl: ClassLoader, name: String): Class<*>? =
        runCatching { Class.forName(name, false, cl) }
            .onFailure {
                HookLog.d(
                    "reflect",
                    "class_miss name=$name loader=${cl.javaClass.simpleName} err=${it.javaClass.simpleName}",
                )
            }
            .getOrNull()

    fun method(cl: ClassLoader, className: String, methodName: String, vararg params: Class<*>): Method? =
        runCatching {
            Class.forName(className, false, cl).getDeclaredMethod(methodName, *params)
                .apply { isAccessible = true }
        }
            .onFailure {
                HookLog.d(
                    "reflect",
                    "method_miss target=$className#$methodName params=${params.size} err=${it.javaClass.simpleName}",
                )
            }
            .getOrNull()

    @Suppress("unused")
    fun methodsNamed(cl: ClassLoader, className: String, methodName: String): List<Method> =
        runCatching {
            Class.forName(className, false, cl).declaredMethods
                .filter { it.name == methodName }
                .onEach { it.isAccessible = true }
        }
            .onFailure {
                HookLog.d(
                    "reflect",
                    "methods_miss target=$className#$methodName err=${it.javaClass.simpleName}",
                )
            }
            .getOrDefault(emptyList())

    fun fieldOf(instance: Any?, name: String): Field? {
        val target = instance ?: run {
            HookLog.d("reflect", "field_miss field=$name reason=null_instance")
            return null
        }
        var c: Class<*>? = target.javaClass
        while (c != null) {
            try {
                return c.getDeclaredField(name).apply { isAccessible = true }
            } catch (_: NoSuchFieldException) {
                c = c.superclass
            } catch (t: Throwable) {
                HookLog.d(
                    "reflect",
                    "field_miss cls=${target.javaClass.name} field=$name err=${t.javaClass.simpleName}",
                )
                return null
            }
        }
        HookLog.d("reflect", "field_miss cls=${target.javaClass.name} field=$name")
        return null
    }

    fun getField(instance: Any?, name: String): Any? {
        val f = fieldOf(instance, name) ?: return null
        return runCatching { f.get(instance) }
            .onFailure { HookLog.w("reflect", "field_get_failed cls=${instance?.javaClass?.name} field=$name", it) }
            .getOrNull()
    }

    @Suppress("unused")
    fun setField(instance: Any?, name: String, value: Any?) {
        val f = fieldOf(instance, name) ?: return
        runCatching { f.set(instance, value) }
            .onFailure { HookLog.w("reflect", "field_set_failed cls=${instance?.javaClass?.name} field=$name", it) }
    }
}
