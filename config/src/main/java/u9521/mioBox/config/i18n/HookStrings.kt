package u9521.mioBox.config.i18n

import u9521.mioBox.config.i18n.HookStrings.TABLE
import java.util.Locale

/**
 * Centralized user-facing copy shown inside hooked processes (e.g. Toasts), NEVER for logs (all
 * logs use plain English via `HookLog`). Target processes cannot read the app's resources, so the
 * copy lives here as plain Kotlin shared through the :config module.
 *
 * Messages are managed by [Id]: add a new message by adding an [Id] entry and one [TABLE] row; add a
 * language by adding one [Lang] entry (e.g. `JA("ja")`). Any language missing a translation falls back
 * to [Lang.EN], then to the first declared variant, so translations can be filled in incrementally.
 *
 * Placeholders use `{0}`, `{1}`, ... filled from the `args` passed to [get].
 */
object HookStrings {

    /** Supported languages; the active one comes from the process locale, English is the fallback. */
    enum class Lang(val code: String) { EN("en"), ZH("zh") }

    /** Message identifiers. Add new user-facing copy here. */
    enum class Id {
        STALE_TABLE_TOAST,
        RESTART_HOST_TOAST,
        RESTART_HOST_DEVICE_NAME,
        NO_DEFAULT_BROWSER_TOAST,
    }

    private val active: Lang by lazy {
        val code = Locale.getDefault().language.lowercase(Locale.ROOT)
        Lang.entries.firstOrNull { code.startsWith(it.code) } ?: Lang.EN
    }

    private val TABLE: Map<Id, Map<Lang, String>> = mapOf(
        Id.STALE_TABLE_TOAST to mapOf(
            Lang.EN to "Deobfuscation table is outdated. Please open MIOBox to update it.",
            Lang.ZH to "反混淆表已过期，请打开 MIOBox 更新",
        ),
        Id.RESTART_HOST_TOAST to mapOf(
            Lang.EN to "Settings changed; restart {0} for changes to take effect",
            Lang.ZH to "配置已变更，重启 {0} 后生效",
        ),
        Id.RESTART_HOST_DEVICE_NAME to mapOf(
            Lang.EN to "the device",
            Lang.ZH to "设备",
        ),
        Id.NO_DEFAULT_BROWSER_TOAST to mapOf(
            Lang.EN to "No default browser found",
            Lang.ZH to "未找到默认浏览器",
        ),
    )

    private val PLACEHOLDER_REGEX = Regex("""\{(\d+)\}""")

    /** Resolve [id] for the active language and fill `{n}` placeholders from [args]. */
    fun get(id: Id, vararg args: Any?): String {
        val byLang = TABLE[id] ?: return id.name
        val template = byLang[active] ?: byLang[Lang.EN] ?: byLang.values.first()
        if (args.isEmpty()) return template

        return PLACEHOLDER_REGEX.replace(template) { matchResult ->
            val index = matchResult.groupValues[1].toIntOrNull()
            if (index != null && index in args.indices) {
                args[index]?.toString() ?: ""
            } else {
                matchResult.value
            }
        }
    }
}
