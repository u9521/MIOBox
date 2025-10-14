package u9521.mioBox.hook.base

import java.lang.reflect.Field

/**
 * Snapshot/restore helper for fields a feature mutates (usually static flags).
 *
 * The first [set] records the original value. [restore] writes it back only while the field
 * still holds the value written by this restorer, so a later external change is never clobbered.
 */
class FieldRestorer(private val target: Any?, private val field: Field) {
    private var original: Any? = null
    private var written: Any? = null
    private var touched = false

    private val fieldId: String = "${field.declaringClass.name}#${field.name}"

    init {
        runCatching { field.isAccessible = true }
            .onFailure { HookLog.w("reflect", "field_restorer_failed field=$fieldId op=setAccessible", it) }
    }

    fun set(value: Any?) {
        if (!touched) {
            original = runCatching { field.get(target) }
                .onFailure { HookLog.w("reflect", "field_restorer_failed field=$fieldId op=get_original", it) }
                .getOrNull()
            touched = true
        }
        runCatching { field.set(target, value) }
            .onFailure { HookLog.w("reflect", "field_restorer_failed field=$fieldId op=set", it) }
        written = value
    }

    fun restore() {
        if (!touched) return
        val current = runCatching { field.get(target) }
            .onFailure { HookLog.w("reflect", "field_restorer_failed field=$fieldId op=get_current", it) }
            .getOrNull()
        if (current == written) {
            runCatching { field.set(target, original) }
                .onFailure { HookLog.w("reflect", "field_restorer_failed field=$fieldId op=restore", it) }
        }
    }
}
