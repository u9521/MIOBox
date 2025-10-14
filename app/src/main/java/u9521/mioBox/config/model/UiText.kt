package u9521.mioBox.config.model

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.res.stringResource

/**
 * A wrapper class that unifies `@StringRes` and literal `String`.
 *
 * Usage:
 *   R.string.xxx.t        -> UiText.Res
 *   "some text".t         -> UiText.Literal
 *   uiText.resolve()      -> Use inside @Composable
 *   uiText.resolve(ctx)   -> Use outside @Composable
 */
@Stable
sealed class UiText {

    /** Literal string value. */
    data class Literal(val value: String) : UiText() {
        override fun toString(): String = value
    }

    /** Android string resource ID. */
    data class Res(@get:StringRes val id: Int) : UiText() {
        override fun toString(): String = "StringRes($id)"
    }

    /** Android string resource ID with formatting arguments. */
    data class ResFormat(@get:StringRes val id: Int, val args: List<Any>) : UiText() {
        override fun toString(): String = "StringRes($id, args=$args)"
    }

    /** Resolves to a String in a Compose context. */
    @Composable
    fun resolve(): String = when (this) {
        is Literal -> value
        is Res -> stringResource(id)
        is ResFormat -> {
            val resolvedArgs = args.map { if (it is UiText) it.resolve() else it }.toTypedArray()
            stringResource(id, *resolvedArgs)
        }
    }

    /** Resolves to a String in a non-Compose context (requires Context). */
    fun resolve(context: Context): String = when (this) {
        is Literal -> value
        is Res -> context.getString(id)
        is ResFormat -> {
            val resolvedArgs = args.map { if (it is UiText) it.resolve(context) else it }.toTypedArray()
            context.getString(id, *resolvedArgs)
        }
    }
}

/** "text".t  -> UiText.Literal */
inline val String.t: UiText get() = UiText.Literal(this)

/** R.string.xxx.t  -> UiText.Res */
inline val @receiver:StringRes Int.t: UiText get() = UiText.Res(this)

/** R.string.xxx.t("arg1", 42)  -> UiText.ResFormat */
fun @receiver:StringRes Int.t(vararg args: Any): UiText = UiText.ResFormat(this, args.toList())
