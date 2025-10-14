package u9521.mioBox.ui.screen.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.res.Resources
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import u9521.mioBox.BuildConfig
import u9521.mioBox.R
import u9521.mioBox.config.store.BackupDocument
import u9521.mioBox.config.store.BackupFormatException
import u9521.mioBox.config.store.ConfigBackupCodec
import u9521.mioBox.config.store.ConfigSnapshot
import u9521.mioBox.config.store.ConfigStore
import u9521.mioBox.config.store.RestoreResult
import u9521.mioBox.foundation.system.LspServiceState
import u9521.mioBox.ui.util.UiMessage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

private const val MAX_BACKUP_BYTES = 4 * 1024 * 1024

private val BACKUP_OPEN_MIME_TYPES = arrayOf(
    "application/json",
    "text/plain",
    "application/octet-stream",
    "*/*",
)

private val BACKUP_FILENAME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.US)

private class BackupTooLargeException : IOException()

@Immutable
data class BackupErrorDialog(
    val title: String,
    val message: String,
)

/**
 * Backup and restore state for the Settings tab: frozen backup snapshot, decoded restore
 * preview, single-button error dialog, busy guard, and one-shot snackbar message.
 */
@Stable
class SettingsBackupState {
    var isBusy by mutableStateOf(false)
        private set

    var pendingBackup by mutableStateOf<ConfigSnapshot?>(null)
        private set

    var showMemoryBackupConfirm by mutableStateOf(false)
        private set

    var pendingRestore by mutableStateOf<BackupDocument?>(null)
        private set

    var errorDialog by mutableStateOf<BackupErrorDialog?>(null)
        private set

    var message by mutableStateOf<UiMessage?>(null)
        private set

    val memoryBackupConfirmCount: Int?
        get() = if (showMemoryBackupConfirm) pendingBackup?.entries?.size else null

    fun consumeMessage(id: Long) {
        if (message?.id == id) message = null
    }

    internal fun setBusy(busy: Boolean) {
        isBusy = busy
    }

    internal fun stageDirectBackup(snapshot: ConfigSnapshot) {
        pendingBackup = snapshot
        showMemoryBackupConfirm = false
    }

    internal fun stageMemoryBackupConfirm(snapshot: ConfigSnapshot) {
        pendingBackup = snapshot
        showMemoryBackupConfirm = true
    }

    internal fun hideMemoryBackupConfirm() {
        showMemoryBackupConfirm = false
    }

    internal fun dismissMemoryBackup() {
        showMemoryBackupConfirm = false
        pendingBackup = null
    }

    internal fun takePendingBackup(): ConfigSnapshot? = pendingBackup.also {
        pendingBackup = null
        showMemoryBackupConfirm = false
    }

    internal fun showRestoreConfirm(document: BackupDocument) {
        pendingRestore = document
    }

    internal fun takePendingRestore(): BackupDocument? = pendingRestore.also { pendingRestore = null }

    internal fun dismissRestore() {
        pendingRestore = null
    }

    internal fun showError(title: String, message: String) {
        errorDialog = BackupErrorDialog(title = title, message = message)
    }

    internal fun dismissError() {
        errorDialog = null
    }

    internal fun postMessage(text: String) {
        message = UiMessage(text = text)
    }
}

@Stable
class SettingsBackupController internal constructor(
    val requestBackup: () -> Unit,
    val confirmMemoryBackup: () -> Unit,
    val dismissMemoryBackup: () -> Unit,
    val requestRestore: () -> Unit,
    val confirmRestore: () -> Unit,
    val dismissRestore: () -> Unit,
    val dismissError: () -> Unit,
)

@Composable
fun rememberSettingsBackupState(): SettingsBackupState = remember { SettingsBackupState() }

@Composable
fun rememberSettingsBackupController(
    state: SettingsBackupState,
    store: ConfigStore,
    serviceState: LspServiceState,
): SettingsBackupController {
    val appContext = LocalContext.current.applicationContext
    val currentResources by rememberUpdatedState(LocalResources.current)
    val scope = rememberCoroutineScope()
    val currentServiceState by rememberUpdatedState(serviceState)

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val snapshot = state.takePendingBackup()
        if (uri == null || snapshot == null || state.isBusy) return@rememberLauncherForActivityResult
        state.setBusy(true)
        scope.launch {
            try {
                withContext(NonCancellable + Dispatchers.IO) {
                    val json = ConfigBackupCodec.encode(
                        entries = snapshot.entries,
                        appVersion = BuildConfig.VERSION_NAME,
                    )
                    writeUtf8Document(appContext, uri, json)
                }
                val text = if (snapshot.isPersistent) {
                    currentResources.getString(R.string.backup_success_persistent, snapshot.entries.size)
                } else {
                    currentResources.getString(R.string.backup_success_memory, snapshot.entries.size)
                }
                state.postMessage(text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                state.showError(
                    title = currentResources.getString(R.string.backup_failed_title),
                    message = currentResources.getString(R.string.backup_error_io, errorDetail(e)),
                )
            } finally {
                state.setBusy(false)
            }
        }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null || state.isBusy) return@rememberLauncherForActivityResult
        state.setBusy(true)
        scope.launch {
            try {
                val document = withContext(Dispatchers.IO) {
                    val text = readUtf8Bounded(appContext, uri)
                    ConfigBackupCodec.decode(text)
                }
                state.showRestoreConfirm(document)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                state.showError(
                    title = currentResources.getString(R.string.restore_failed_title),
                    message = restoreDecodeErrorMessage(currentResources, e),
                )
            } finally {
                state.setBusy(false)
            }
        }
    }

    fun launchCreateDocument() {
        try {
            createDocumentLauncher.launch(defaultBackupFilename())
        } catch (_: ActivityNotFoundException) {
            state.dismissMemoryBackup()
            state.showError(
                title = currentResources.getString(R.string.backup_failed_title),
                message = currentResources.getString(R.string.backup_restore_error_no_picker),
            )
        }
    }

    return remember(state, store, appContext) {
        SettingsBackupController(
            requestBackup = {
                if (!state.isBusy) {
                    state.setBusy(true)
                    scope.launch {
                        val snapshot = try {
                            withContext(Dispatchers.IO) { store.snapshot() }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            state.showError(
                                title = currentResources.getString(R.string.backup_failed_title),
                                message = currentResources.getString(R.string.backup_error_io, errorDetail(e)),
                            )
                            null
                        } finally {
                            state.setBusy(false)
                        }
                        if (snapshot != null) {
                            if (snapshot.isPersistent) {
                                state.stageDirectBackup(snapshot)
                                launchCreateDocument()
                            } else {
                                state.stageMemoryBackupConfirm(snapshot)
                            }
                        }
                    }
                }
            },
            confirmMemoryBackup = {
                if (!state.isBusy) {
                    state.hideMemoryBackupConfirm()
                    if (state.pendingBackup != null) {
                        launchCreateDocument()
                    }
                }
            },
            dismissMemoryBackup = state::dismissMemoryBackup,
            requestRestore = {
                if (!state.isBusy) {
                    try {
                        openDocumentLauncher.launch(BACKUP_OPEN_MIME_TYPES)
                    } catch (_: ActivityNotFoundException) {
                        state.showError(
                            title = currentResources.getString(R.string.restore_failed_title),
                            message = currentResources.getString(R.string.backup_restore_error_no_picker),
                        )
                    }
                }
            },
            confirmRestore = {
                if (!state.isBusy) {
                    val doc = state.takePendingRestore()
                    if (doc != null) {
                        val expectedPersistent = currentServiceState == LspServiceState.Ready
                        state.setBusy(true)
                        scope.launch {
                            try {
                                val result = withContext(NonCancellable + Dispatchers.IO) {
                                    store.restore(
                                        data = doc.entries,
                                        clearFirst = true,
                                        expectedPersistent = expectedPersistent,
                                        emitWriteEvent = false,
                                    )
                                }
                                when (result) {
                                    is RestoreResult.Applied -> {
                                        val text = if (result.isPersistent) {
                                            currentResources.getString(
                                                R.string.restore_success_persistent,
                                                result.count,
                                            )
                                        } else {
                                            currentResources.getString(R.string.restore_success_memory, result.count)
                                        }
                                        state.postMessage(text)
                                    }

                                    is RestoreResult.TargetChanged -> {
                                        state.showError(
                                            title = currentResources.getString(R.string.restore_failed_title),
                                            message = currentResources.getString(R.string.restore_error_target_changed),
                                        )
                                    }
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                state.showError(
                                    title = currentResources.getString(R.string.restore_failed_title),
                                    message = currentResources.getString(R.string.restore_error_io, errorDetail(e)),
                                )
                            } finally {
                                state.setBusy(false)
                            }
                        }
                    }
                }
            },
            dismissRestore = state::dismissRestore,
            dismissError = state::dismissError,
        )
    }
}

internal fun formatBackupTimestamp(raw: String): String {
    if (raw.isBlank()) return ""
    return runCatching {
        OffsetDateTime.parse(raw)
            .atZoneSameInstant(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM))
    }.getOrDefault(raw)
}

private fun defaultBackupFilename(): String =
    "miobox_backup_${LocalDateTime.now().format(BACKUP_FILENAME_FORMATTER)}.json"

private fun writeUtf8Document(context: Context, uri: Uri, content: String) {
    val resolver = context.contentResolver
    val stream = try {
        resolver.openOutputStream(uri, "wt")
    } catch (_: UnsupportedOperationException) {
        resolver.openOutputStream(uri)
    } catch (_: IllegalArgumentException) {
        resolver.openOutputStream(uri)
    } ?: throw IOException("Unable to open output stream")

    stream.use { out ->
        out.write(content.toByteArray(Charsets.UTF_8))
        out.flush()
    }
}

private fun readUtf8Bounded(context: Context, uri: Uri, maxBytes: Int = MAX_BACKUP_BYTES): String {
    val stream = context.contentResolver.openInputStream(uri)
        ?: throw IOException("Unable to open input stream")
    return stream.use { input ->
        val buffer = ByteArray(8192)
        val out = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) throw BackupTooLargeException()
            out.write(buffer, 0, read)
        }
        out.toString(Charsets.UTF_8.name())
    }
}

private fun restoreDecodeErrorMessage(resources: Resources, error: Throwable): String = when (error) {
    is BackupTooLargeException -> resources.getString(R.string.restore_error_too_large)
    is BackupFormatException.UnsupportedVersion ->
        resources.getString(R.string.restore_error_unsupported_version, error.version)

    is BackupFormatException.InvalidJson,
    is BackupFormatException.MissingVersion,
    is BackupFormatException.MissingEntries,
        -> resources.getString(R.string.restore_error_invalid_format)

    is BackupFormatException.InvalidEntry ->
        resources.getString(R.string.restore_error_invalid_entry, error.key, error.detail)

    else -> resources.getString(R.string.restore_error_io, errorDetail(error))
}

private fun errorDetail(error: Throwable): String =
    error.localizedMessage ?: error.message ?: error::class.java.simpleName
