package u9521.mioBox.ui.config.widget

import android.net.MacAddress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import u9521.mioBox.R
import u9521.mioBox.config.model.MacEditorTag
import u9521.mioBox.config.model.StringFieldConfig
import u9521.mioBox.config.model.StringKey
import u9521.mioBox.ui.component.breeze.list.SegmentedNavItem
import u9521.mioBox.ui.component.breeze.overlay.BreezeOverlaySheet
import kotlin.random.Random

/**
 * A concrete custom widget that shows the extension seam: it implements [CustomWidgetScope] like the
 * built-ins and reads/writes its value through the low-level [CustomWidgetScope.store].
 */
internal fun installExampleWidgets() {
    ConfigWidgetRegistry.register(MacEditorTag, StringFieldConfig::class.java, 1) { MacEditorRow() }
}

/** String widget: edit a MAC address in a bottom sheet, by hand or generated; validates the format. */
@Composable
private fun CustomWidgetScope.MacEditorRow() {
    val source = node.sources[0] as StringKey
    val current by store.state(source)
    var editing by remember { mutableStateOf(false) }
    SegmentedNavItem(
        title = title,
        summary = summary,
        enabled = enabled,
        trailing = {
            Text(
                text = current.ifEmpty { "-" },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 160.dp),
            )
        },
        onClick = { if (enabled) editing = true },
    )
    // The sheet is composed only while editing; scrim/back hide it before editing flips, so the
    // slide-out plays. The confirm button hides first, then saves.
    if (editing) {
        MacEditSheet(
            initial = current,
            defaultValue = source.default,
            title = title,
            onDismiss = { editing = false },
            onSave = { mac ->
                store.put(source, mac)
                editing = false
            },
        )
    }
}

/**
 * Bottom sheet that edits a MAC address, validating the format before saving.
 *
 * Validation and normalization both go through Android's [android.net.MacAddress]: any format it
 * accepts saves as the canonical colon form. Restore fills the node's declared default, and a
 * generated value is a locally-administered unicast address.
 */
@Composable
private fun MacEditSheet(
    initial: String,
    defaultValue: String,
    title: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    val state = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    var text by remember { mutableStateOf(initial) }
    val scope = rememberCoroutineScope()
    val normalized = normalizedMac(text)
    val showError = text.isNotBlank() && normalized == null
    val resetEnabled = text != defaultValue

    BreezeOverlaySheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 0.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = { text = defaultValue },
                    enabled = resetEnabled,
                    shapes = ButtonDefaults.shapes(),
                ) { Text(stringResource(R.string.input_restore)) }
                Button(
                    onClick = {
                        normalized?.let { mac ->
                            scope.launch {
                                state.hide()
                                onSave(mac)
                            }
                        }
                    },
                    enabled = normalized != null,
                    shapes = ButtonDefaults.shapes(),
                ) { Text(stringResource(R.string.done)) }
            }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text(stringResource(R.string.mac_address_label)) },
                isError = showError,
                supportingText = if (showError) {
                    { Text(stringResource(R.string.mac_invalid)) }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = { text = randomMac() }) {
                Text(stringResource(R.string.mac_random))
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * Parses [raw] with Android's [MacAddress]; returns its canonical colon form, or `null` when the
 * text is not a MAC address. This is the single source of truth for both validation and saving.
 */
private fun normalizedMac(raw: String): String? =
    try {
        MacAddress.fromString(raw.trim()).toString()
    } catch (_: IllegalArgumentException) {
        null
    }

/** A random locally-administered unicast MAC (multicast bit cleared, local bit set). */
private fun randomMac(): String {
    val bytes = ByteArray(6) { Random.nextInt(256).toByte() }
    bytes[0] = ((bytes[0].toInt() and 0xFE) or 0x02).toByte()
    return bytes.joinToString(":") { "%02X".format(it.toInt() and 0xFF) }
}
