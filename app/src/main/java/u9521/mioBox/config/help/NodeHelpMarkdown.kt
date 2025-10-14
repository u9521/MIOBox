package u9521.mioBox.config.help

import android.content.Context
import android.net.Uri
import u9521.mioBox.R
import u9521.mioBox.config.model.ApplyEffect
import u9521.mioBox.config.model.BoolKey
import u9521.mioBox.config.model.ColorFieldConfig
import u9521.mioBox.config.model.ColorPickerTag
import u9521.mioBox.config.model.ConfigNode
import u9521.mioBox.config.model.FloatFieldConfig
import u9521.mioBox.config.model.FloatKey
import u9521.mioBox.config.model.IntFieldConfig
import u9521.mioBox.config.model.IntKey
import u9521.mioBox.config.model.LongFieldConfig
import u9521.mioBox.config.model.LongKey
import u9521.mioBox.config.model.PrefKey
import u9521.mioBox.config.model.StringFieldConfig
import u9521.mioBox.config.model.StringKey
import u9521.mioBox.config.model.StringSetKey
import u9521.mioBox.config.scopes.PLAYGROUND_SCOPE_ID
import u9521.mioBox.config.tree.ConfigTree
import java.util.Locale

/**
 * Renders one [ConfigNode] as the localized markdown body of its help sheet.
 *
 * Sections are omitted when empty so pure containers and info rows stay concise:
 * 1. Title & summary quote
 * 2. User-facing status table (current, default, apply effect / entries)
 * 3. Active alerts (display-state gating reason, failed DexKit queries)
 * 4. Optional detailed note (`NodeMeta.helpNote`)
 * 5. Technical details footer (scope, storage key, path, copyable deep-link URL scheme)
 */
fun ConfigNode.toHelpMarkdown(
    context: Context,
    tree: ConfigTree,
    failedDexQueries: List<String> = emptyList(),
): String = buildString {
    appendLine("# ${name.resolve(context)}")

    summary?.resolve(context)?.takeIf { it.isNotBlank() }?.let {
        appendLine()
        appendLine("> $it")
    }

    val statusRows = buildStatusRows(context, tree)
    if (statusRows.isNotEmpty()) {
        appendLine()
        appendLine("| | |")
        appendLine("| --- | --- |")
        statusRows.forEach { (label, value) ->
            appendLine("| $label | $value |")
        }
    }

    tree.describeDisplayState(key)?.resolve(context)?.let { reason ->
        appendLine()
        appendLine("> **$reason**")
    }

    if (failedDexQueries.isNotEmpty()) {
        val queryList = failedDexQueries.joinToString(", ") { "`$it`" }
        appendLine()
        appendLine("> **${context.getString(R.string.help_dex_failed_warning, queryList)}**")
    }

    meta.helpNote?.resolve(context)?.takeIf { it.isNotBlank() }?.let { note ->
        appendLine()
        appendLine(note)
    }

    val techRows = buildTechnicalRows(context, tree)
    val deepLink = deepLinkUri(tree)
    if (techRows.isNotEmpty() || deepLink != null) {
        appendLine()
        appendLine("---")
        appendLine()
        appendLine("### ${context.getString(R.string.help_section_technical)}")
        if (techRows.isNotEmpty()) {
            appendLine()
            techRows.forEach { (label, value) ->
                appendLine("- **$label**: $value")
            }
        }
        if (deepLink != null) {
            appendLine()
            appendLine("```url")
            appendLine(deepLink)
            appendLine("```")
        }
    }
}

private fun ConfigNode.buildStatusRows(
    context: Context,
    tree: ConfigTree,
): List<Pair<String, String>> = when (this) {
    is ConfigNode.Field -> if (sources.isEmpty()) {
        emptyList()
    } else {
        buildList {
            add(context.getString(R.string.help_label_current) to currentValue(context, tree))
            defaultValueText(context)?.let {
                add(context.getString(R.string.help_label_default) to it)
            }
            add(context.getString(R.string.help_label_effect) to meta.applyEffect.resolve(context))
        }
    }

    is ConfigNode.SubPage -> buildList {
        switchKey?.let { key ->
            add(context.getString(R.string.help_label_current) to key.currentText(context, tree))
            add(context.getString(R.string.help_label_default) to boolLabel(context, key.default))
            add(context.getString(R.string.help_label_effect) to meta.applyEffect.resolve(context))
        }
        add(
            context.getString(R.string.help_label_entries) to
                context.getString(R.string.help_value_entries, children.size),
        )
    }

    is ConfigNode.Category -> listOf(
        context.getString(R.string.help_label_entries) to
            context.getString(R.string.help_value_entries, children.size),
    )
}

private fun ConfigNode.buildTechnicalRows(
    context: Context,
    tree: ConfigTree,
): List<Pair<String, String>> = buildList {
    tree.scopeOf(key)?.let { scopeId ->
        add(context.getString(R.string.help_label_scope) to "`$scopeId`")
    }
    storageKey().takeIf { it.isNotEmpty() }?.let { prefKey ->
        add(context.getString(R.string.help_label_key) to "`$prefKey`")
    }
    val path = tree.ancestorsOf(key).map { it.name.resolve(context) }.filter { it.isNotEmpty() }
    if (path.isNotEmpty()) {
        add(context.getString(R.string.help_label_path) to path.joinToString(" \u203a "))
    }
}

/** Builds the `miobox://` deep link that navigates directly to this node. */
private fun ConfigNode.deepLinkUri(tree: ConfigTree): String? {
    val scopeId = tree.scopeOf(key) ?: return null
    val builder = Uri.Builder().scheme("miobox")
    when {
        scopeId == PLAYGROUND_SCOPE_ID -> builder
            .authority("playground")
            .appendPath("node")
            .appendQueryParameter("node", key)

        this is ConfigNode.SubPage -> builder
            .authority("subpage")
            .appendQueryParameter("node", key)

        else -> builder
            .authority("node")
            .appendQueryParameter("node", key)
    }
    return builder.build().toString()
}

private fun ApplyEffect.resolve(context: Context): String = when (this) {
    ApplyEffect.HotReload -> context.getString(R.string.help_effect_hot)
    ApplyEffect.RestartScope -> context.getString(R.string.help_effect_restart_scope)
    ApplyEffect.RestartDevice -> context.getString(R.string.help_effect_restart_device)
    is ApplyEffect.Custom -> description.resolve(context)
}

/** The SharedPreferences key(s) this node writes, or an empty string for pure containers. */
private fun ConfigNode.storageKey(): String = when (this) {
    is ConfigNode.Category -> ""
    is ConfigNode.SubPage -> switchKey?.name.orEmpty()
    is ConfigNode.Field -> when (sources.size) {
        0 -> ""
        1 -> sources[0].name
        else -> sources.joinToString("..") { it.name }
    }
}

/** Declared default as the user would see it. */
private fun ConfigNode.Field.defaultValueText(context: Context): String? = when {
    widget == ColorPickerTag && sources.size == 1 && sources[0] is IntKey -> {
        val allowAlpha = (config as? ColorFieldConfig)?.allowAlpha == true
        formatColorHex((sources[0] as IntKey).default, allowAlpha)
    }

    sources.isEmpty() -> null
    sources.size == 1 -> formatFieldValue(context, sources[0], isDefault = true, tree = null)
    else -> sources.joinToString("..") {
        formatFieldValue(context, it, isDefault = true, tree = null) ?: "-"
    }
}

/** Stored value as the user would see it. */
private fun ConfigNode.Field.currentValue(context: Context, tree: ConfigTree): String = when {
    widget == ColorPickerTag && sources.size == 1 && sources[0] is IntKey -> {
        val allowAlpha = (config as? ColorFieldConfig)?.allowAlpha == true
        formatColorHex(tree.store.get(sources[0] as IntKey), allowAlpha)
    }

    sources.isEmpty() -> "-"
    sources.size == 1 -> formatFieldValue(context, sources[0], isDefault = false, tree = tree) ?: "-"
    else -> sources.joinToString("..") {
        formatFieldValue(context, it, isDefault = false, tree = tree) ?: "-"
    }
}

private fun ConfigNode.Field.formatFieldValue(
    context: Context,
    prefKey: PrefKey<*>,
    isDefault: Boolean,
    tree: ConfigTree?,
): String? {
    val unitSuffix = when (val cfg = config) {
        is IntFieldConfig -> cfg.unit?.resolve(context)?.let { " $it" }.orEmpty()
        is LongFieldConfig -> cfg.unit?.resolve(context)?.let { " $it" }.orEmpty()
        is FloatFieldConfig -> cfg.unit?.resolve(context)?.let { " $it" }.orEmpty()
        else -> ""
    }

    return when (prefKey) {
        is BoolKey -> {
            val value = if (isDefault) prefKey.default else tree!!.store.get(prefKey)
            boolLabel(context, value)
        }

        is IntKey -> {
            val value = if (isDefault) prefKey.default else tree!!.store.get(prefKey)
            "$value$unitSuffix"
        }

        is LongKey -> {
            val value = if (isDefault) prefKey.default else tree!!.store.get(prefKey)
            "$value$unitSuffix"
        }

        is FloatKey -> {
            val value = if (isDefault) prefKey.default else tree!!.store.get(prefKey)
            "$value$unitSuffix"
        }

        is StringKey -> {
            val value = if (isDefault) prefKey.default else tree!!.store.get(prefKey)
            if (value.isEmpty()) {
                if (isDefault) null else "-"
            } else {
                val optionLabel = (config as? StringFieldConfig)?.options
                    ?.firstOrNull { it.value == value }
                    ?.label
                    ?.resolve(context)
                optionLabel ?: "`$value`"
            }
        }

        is StringSetKey -> {
            val value = if (isDefault) prefKey.default else tree!!.store.get(prefKey)
            if (value.isEmpty()) {
                if (isDefault) null else "-"
            } else {
                value.joinToString(", ")
            }
        }
    }
}

private fun formatColorHex(argb: Int, allowAlpha: Boolean): String =
    if (allowAlpha) {
        String.format(Locale.ROOT, "#%08X", argb)
    } else {
        String.format(Locale.ROOT, "#%06X", argb and 0xFFFFFF)
    }

private fun boolLabel(context: Context, value: Boolean): String =
    context.getString(if (value) R.string.help_value_on else R.string.help_value_off)

private fun BoolKey.currentText(context: Context, tree: ConfigTree): String =
    boolLabel(context, tree.store.get(this))
