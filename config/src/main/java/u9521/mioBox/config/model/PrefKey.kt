package u9521.mioBox.config.model

import kotlin.properties.PropertyDelegateProvider
import kotlin.properties.ReadOnlyProperty

/**
 * Base class for key containers that explicitly declare their SharedPreferences key prefix,
 * avoiding runtime reflection (`::class.simpleName`) issues such as `Keys$` outer-class prefixes
 * or R8 class-name obfuscation.
 */
abstract class PrefKeyGroup(internal val prefix: String)

/**
 * Strongly-typed SharedPreferences key carrying both storage key [name] and single-source-of-truth [default] value.
 */
sealed class PrefKey<T : Any> {
    abstract val name: String
    abstract val default: T

    override fun toString(): String = name
}

data class BoolKey(
    override val name: String,
    override val default: Boolean = false,
) : PrefKey<Boolean>() {
    override fun toString(): String = name
}

data class IntKey(
    override val name: String,
    override val default: Int = 0,
) : PrefKey<Int>() {
    override fun toString(): String = name
}

data class LongKey(
    override val name: String,
    override val default: Long = 0L,
) : PrefKey<Long>() {
    override fun toString(): String = name
}

data class FloatKey(
    override val name: String,
    override val default: Float = 0f,
) : PrefKey<Float>() {
    override fun toString(): String = name
}

data class StringKey(
    override val name: String,
    override val default: String = "",
) : PrefKey<String>() {
    override fun toString(): String = name
}

data class StringSetKey(
    override val name: String,
    override val default: Set<String> = emptySet(),
) : PrefKey<Set<String>>() {
    override fun toString(): String = name
}

fun boolKey(
    default: Boolean = false,
    customName: String? = null,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, BoolKey>> =
    prefKeyDelegate(customName) { name -> BoolKey(name, default) }

fun intKey(
    default: Int = 0,
    customName: String? = null,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, IntKey>> =
    prefKeyDelegate(customName) { name -> IntKey(name, default) }

fun longKey(
    default: Long = 0L,
    customName: String? = null,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, LongKey>> =
    prefKeyDelegate(customName) { name -> LongKey(name, default) }

fun floatKey(
    default: Float = 0f,
    customName: String? = null,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, FloatKey>> =
    prefKeyDelegate(customName) { name -> FloatKey(name, default) }

fun stringKey(
    default: String = "",
    customName: String? = null,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, StringKey>> =
    prefKeyDelegate(customName) { name -> StringKey(name, default) }

fun stringSetKey(
    default: Set<String> = emptySet(),
    customName: String? = null,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, StringSetKey>> =
    prefKeyDelegate(customName) { name -> StringSetKey(name, default) }

private fun <K : PrefKey<*>> prefKeyDelegate(
    customName: String?,
    factory: (String) -> K,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, K>> =
    PropertyDelegateProvider { thisRef, property ->
        // Derive key name once at object initialization to avoid regex/reflection on every read.
        val key = factory(deriveKeyName(thisRef, property.name, customName))
        ReadOnlyProperty { _, _ -> key }
    }

private fun deriveKeyName(
    thisRef: Any?,
    propName: String,
    customName: String?,
): String {
    if (customName != null) {
        return customName
    }
    val propertyName = propName.camelToSnakeCase()
    val rawPrefix = when (thisRef) {
        is PrefKeyGroup -> thisRef.prefix
        null -> ""
        else -> thisRef::class.java.name
            .substringAfterLast('.')
            .substringAfterLast('$')
            .takeIf { it != "Keys" }
            .orEmpty()
    }
    val prefix = if (rawPrefix.isNotEmpty()) rawPrefix.lowercase() + "_" else ""
    return prefix + propertyName
}

private val camelRegex = "(?<=[a-zA-Z])[A-Z]".toRegex()

private fun String.camelToSnakeCase(): String =
    camelRegex.replace(this) { "_${it.value}" }.lowercase()
