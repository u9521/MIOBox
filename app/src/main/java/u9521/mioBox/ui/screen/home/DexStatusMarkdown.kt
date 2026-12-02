package u9521.mioBox.ui.screen.home

import android.content.Context
import androidx.annotation.StringRes
import org.json.JSONObject
import u9521.mioBox.R
import u9521.mioBox.config.deobfuscation.DexTable
import u9521.mioBox.config.deobfuscation.QueryStatus
import u9521.mioBox.foundation.dexkit.DexKitRepository
import u9521.mioBox.foundation.dexkit.DexState
import u9521.mioBox.foundation.dexkit.DexStatus
import u9521.mioBox.foundation.dexkit.DexTableStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val MAX_PREVIEW_DESCRIPTORS = 5

/** String resource for one [DexState]; shared by the home row and the detail sheet. */
@StringRes
internal fun dexStateRes(state: DexState): Int = when (state) {
    DexState.Ready -> R.string.home_dex_state_ready
    DexState.Generating -> R.string.home_dex_state_generating
    DexState.Stale -> R.string.home_dex_state_stale
    DexState.NotGenerated -> R.string.home_dex_state_not_generated
    DexState.Failed -> R.string.home_dex_state_failed
    DexState.NotInstalled -> R.string.home_dex_state_not_installed
}

@StringRes
private fun queryStatusRes(status: QueryStatus): Int = when (status) {
    QueryStatus.Ok -> R.string.dex_query_ok
    QueryStatus.NotFound -> R.string.dex_query_not_found
    QueryStatus.Ambiguous -> R.string.dex_query_ambiguous
}

/**
 * Builds the Markdown body of the deobfuscation detail sheet: an overview line plus one section per
 * installed scope, carrying its state, package version, stored DEX CRC entries and query results.
 */
internal fun buildDexStatusMarkdown(
    context: Context,
    statuses: List<DexStatus>,
    store: DexTableStore?,
): String {
    val installed = statuses.filter { it.state != DexState.NotInstalled }
    val sb = StringBuilder()
    sb.append("# ").append(context.getString(R.string.home_dex_card_title)).append("\n\n")
    if (installed.isEmpty()) {
        sb.append(context.getString(R.string.dex_sheet_none)).append("\n")
        return sb.toString()
    }
    val ready = installed.count { it.state == DexState.Ready }
    sb.append(context.getString(R.string.dex_sheet_overview, installed.size, ready, DexTable.FORMAT_VERSION))
        .append("\n")

    val df = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    for ((packageName, state, message) in installed) {
        sb.append("\n## ").append(packageName).append("\n\n")
        sb.append("- ")
            .append(context.getString(R.string.dex_sheet_state, context.getString(dexStateRes(state))))
            .append("\n")
        if (message.isNotEmpty()) {
            sb.append("- ").append(context.getString(R.string.dex_sheet_message, message)).append("\n")
        }
        val table = DexKitRepository.cachedTable(packageName) ?: store?.get(packageName)
        if (table != null) {
            val verText = context.getString(
                R.string.dex_sheet_version,
                table.pkgVersion.versionName,
                table.pkgVersion.versionCode,
            )
            sb.append("- ").append(verText).append("\n")
            val schemaText = context.getString(
                R.string.dex_sheet_schema,
                table.schemaVersion,
            )
            sb.append("- ").append(schemaText).append("\n")
            if (table.pkgVersion.lastUpdateTime > 0) {
                val updatedText = context.getString(
                    R.string.dex_sheet_updated,
                    df.format(Date(table.pkgVersion.lastUpdateTime)),
                )
                sb.append("- ").append(updatedText).append("\n")
            }
            sb.append("- ").append(context.getString(R.string.dex_sheet_crc, table.dexCrc.size)).append("\n")
            if (table.queries.isNotEmpty()) {
                sb.append("\n**").append(context.getString(R.string.dex_sheet_queries)).append("**\n\n")
                for ((id, r) in table.queries) {
                    val countText = context.getString(R.string.dex_sheet_members, r.descriptors.size)
                    sb.append("- `").append(id).append("`: ")
                        .append(context.getString(queryStatusRes(r.status)))
                        .append(" (").append(countText).append(")\n")
                    for (descriptor in r.descriptors.take(MAX_PREVIEW_DESCRIPTORS)) {
                        sb.append("  - `").append(descriptor).append("`\n")
                    }
                    val extra = r.descriptors.size - MAX_PREVIEW_DESCRIPTORS
                    if (extra > 0) {
                        sb.append("  - ")
                            .append(context.getString(R.string.dex_sheet_more_descriptors, extra))
                            .append("\n")
                    }
                }
            }
        }
    }
    return sb.toString()
}

/** Dumps every installed scope's stored `DexTable` as formatted JSON for debugging. */
internal fun buildDexDebugInfo(
    statuses: List<DexStatus>,
    store: DexTableStore?,
): String {
    val root = JSONObject()
    val packages = statuses
        .filter { it.state != DexState.NotInstalled }
        .map { it.packageName }
        .ifEmpty { DexKitRepository.requiringPackages }
    for (pkg in packages) {
        val table = DexKitRepository.cachedTable(pkg) ?: store?.get(pkg)
        root.put(pkg, table?.let { JSONObject(it.toJson()) } ?: JSONObject.NULL)
    }
    return root.toString(2)
}
