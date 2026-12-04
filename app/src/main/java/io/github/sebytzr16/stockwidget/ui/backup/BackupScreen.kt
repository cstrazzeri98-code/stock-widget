package io.github.sebytzr16.stockwidget.ui.backup

import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sebytzr16.stockwidget.BuildConfig
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.backup.Backup
import io.github.sebytzr16.stockwidget.core.backup.BackupBundle
import io.github.sebytzr16.stockwidget.core.backup.BackupEncryption
import io.github.sebytzr16.stockwidget.core.backup.BackupException
import io.github.sebytzr16.stockwidget.core.backup.BackupProblem
import io.github.sebytzr16.stockwidget.core.backup.BackupRestoreTicket
import io.github.sebytzr16.stockwidget.core.backup.RestoreMode
import io.github.sebytzr16.stockwidget.core.AutoBackupFrequency
import io.github.sebytzr16.stockwidget.core.Settings
import io.github.sebytzr16.stockwidget.repository
import io.github.sebytzr16.stockwidget.ui.components.AppIcon
import io.github.sebytzr16.stockwidget.ui.components.Segmented
import io.github.sebytzr16.stockwidget.ui.components.SwitchRow
import io.github.sebytzr16.stockwidget.ui.components.ValueRow
import io.github.sebytzr16.stockwidget.ui.components.SectionCard
import io.github.sebytzr16.stockwidget.work.AutoBackupRunner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BackupScreen(onBack: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val resolver = context.contentResolver
    val repository = context.repository
    val scope = rememberCoroutineScope()
    var encryptedExport by remember { mutableStateOf(false) }
    var askingForExportPassphrase by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<ByteArray?>(null) }
    var encryptedImport by remember { mutableStateOf<ByteArray?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }
    var bundle by remember { mutableStateOf<BackupBundle?>(null) }
    var ticket by remember { mutableStateOf<BackupRestoreTicket?>(null) }
    var mode by remember { mutableStateOf(RestoreMode.REPLACE) }
    val user by repository.user.collectAsStateWithLifecycle()
    val settings = user.settings

    DisposableEffect(Unit) {
        onDispose {
            pendingExport?.fill(0)
            encryptedImport?.fill(0)
        }
    }

    fun runOperation(onFinished: () -> Unit = {}, work: suspend () -> Unit) {
        busy = true
        message = null
        scope.launch {
            try {
                work()
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                message = backupError(failure)
            } catch (_: OutOfMemoryError) {
                // Parsing and merging hold several trees of the file at once.
                message = R.string.backup_size_error
            } finally {
                onFinished()
                busy = false
            }
        }
    }

    fun preview(source: BackupBundle, selected: RestoreMode) {
        bundle = source
        mode = selected
        ticket = null
        runOperation {
            ticket = withContext(Dispatchers.IO) {
                repository.previewBackup(source, selected)
            }
        }
    }

    val createDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val contents = pendingExport
        pendingExport = null
        if (uri == null) {
            contents?.fill(0)
            return@rememberLauncherForActivityResult
        }
        runOperation(onFinished = { contents?.fill(0) }) {
            withContext(NonCancellable + Dispatchers.IO) {
                writeBackupDocument(
                    contents ?: byteArrayOf(),
                    open = {
                        if (contents == null) throw IOException()
                        val descriptor = resolver.openFileDescriptor(uri, "wt") ?: throw IOException()
                        val output = ParcelFileDescriptor.AutoCloseOutputStream(descriptor)
                        object : ExportDestination {
                            override fun write(contents: ByteArray) {
                                output.write(contents)
                                output.flush()
                            }

                            override fun signalFailure() = descriptor.closeWithError("Backup export failed")
                            override fun close() = output.close()
                        }
                    },
                    delete = { DocumentsContract.deleteDocument(resolver, uri) },
                )
            }
            message = R.string.backup_exported
        }
    }

    val openDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        bundle = null
        ticket = null
        mode = RestoreMode.REPLACE
        runOperation {
            val input = withContext(Dispatchers.IO) {
                val stream = resolver.openInputStream(uri) ?: throw IOException()
                stream.use(Backup::read)
            }
            try {
                val source = withContext(Dispatchers.IO) {
                    Backup.decodeIfPlain(input)
                }
                if (source == null) {
                    encryptedImport = input
                } else {
                    bundle = source
                    ticket = withContext(Dispatchers.IO) {
                        repository.previewBackup(source, mode)
                    }
                }
            } finally {
                if (encryptedImport !== input) input.fill(0)
            }
        }
    }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        // Store the folder only once the persisted read/write grant is confirmed; otherwise the
        // worker would show a valid-looking target it cannot actually write to.
        val granted = runCatching { resolver.takePersistableUriPermission(uri, flags) }.isSuccess &&
            resolver.persistedUriPermissions.any {
                it.uri == uri && it.isWritePermission && it.isReadPermission
            }
        if (granted) {
            repository.updateSettings { it.copy(autoBackupFolder = uri.toString()) }
        } else {
            message = R.string.backup_auto_folder_denied
        }
    }

    fun export(passphrase: CharArray?) {
        askingForExportPassphrase = false
        runOperation(onFinished = { passphrase?.fill('\u0000') }) {
            val contents = withContext(Dispatchers.IO) {
                val snapshot = repository.backupSnapshot()
                Backup.encode(BackupBundle(Instant.now(), BuildConfig.VERSION_NAME, snapshot), passphrase)
            }
            pendingExport = contents
            try {
                createDocument.launch("stockwidget-backup-${Instant.now().toString().take(10)}.json")
            } catch (failure: Exception) {
                pendingExport = null
                contents.fill(0)
                throw failure
            }
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.backup_title)) },
            navigationIcon = {
                IconButton(onClick = onBack, enabled = !busy) {
                    AppIcon(R.drawable.ic_back, stringResource(R.string.back))
                }
            },
        )
    }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val ready = !busy && pendingExport == null && encryptedImport == null
            Text(stringResource(R.string.backup_consent))
            SwitchRow(
                stringResource(R.string.backup_encrypt), stringResource(R.string.backup_encrypt_hint),
                encryptedExport, enabled = ready,
            ) { encryptedExport = it }
            Button(
                onClick = {
                    message = null
                    if (encryptedExport) askingForExportPassphrase = true else export(null)
                },
                enabled = ready, modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.backup_export)) }
            OutlinedButton(
                onClick = { openDocument.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) },
                enabled = ready, modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.backup_import)) }
            if (busy) StatusText(R.string.backup_working)
            if (encryptedImport == null) message?.let { StatusText(it) }

            AutoBackupSection(
                settings = settings,
                enabled = ready,
                onFrequency = { frequency ->
                    repository.updateSettings { it.copy(autoBackup = frequency) }
                },
                onPickFolder = { pickFolder.launch(null) },
                onBackupNow = {
                    val folder = settings.autoBackupFolder
                    if (folder.isNotBlank()) {
                        runOperation {
                            try {
                                val name = withContext(Dispatchers.IO) {
                                    AutoBackupRunner.run(
                                        context,
                                        Uri.parse(folder),
                                        // A manual backup runs even with the schedule off; it must
                                        // only stop if the user picks a different folder meanwhile.
                                        stillAllowed = { repository.settings.autoBackupFolder == folder },
                                    )
                                }
                                repository.recordAutoBackup(succeeded = true, fileName = name)
                            } catch (failure: Exception) {
                                repository.recordAutoBackup(succeeded = false, fileName = null)
                                throw failure
                            }
                            message = R.string.backup_exported
                        }
                    }
                },
            )

            bundle?.let { source ->
                RestorePreview(
                    ticket = ticket, mode = mode, enabled = ready,
                    onMode = { preview(source, it) },
                    onConfirm = {
                        val approved = ticket ?: return@RestorePreview
                        runOperation {
                            try {
                                withContext(Dispatchers.IO) {
                                    repository.restoreBackup(approved)
                                }
                            } catch (failure: BackupException) {
                                if (failure.problem == BackupProblem.CHANGED) ticket = null
                                throw failure
                            }
                            ticket = null
                            bundle = null
                            message = R.string.backup_restored
                        }
                    },
                )
            }
        }
    }
    if (askingForExportPassphrase) {
        PassphraseDialog(creating = true, onDismiss = { askingForExportPassphrase = false }, onSubmit = ::export)
    }
    encryptedImport?.let { input ->
        PassphraseDialog(
            creating = false, busy = busy, error = message,
            onDismiss = {
                input.fill(0)
                encryptedImport = null
                message = null
            },
        ) { passphrase ->
            runOperation(onFinished = { passphrase.fill('\u0000') }) {
                val source = try {
                    withContext(Dispatchers.IO) { Backup.decode(input, passphrase) }
                } catch (failure: BackupException) {
                    if (failure.problem != BackupProblem.AUTHENTICATION) {
                        input.fill(0)
                        encryptedImport = null
                    }
                    throw failure
                }
                input.fill(0)
                encryptedImport = null
                bundle = source
                ticket = withContext(Dispatchers.IO) {
                    repository.previewBackup(source, mode)
                }
            }
        }
    }
}

@Composable
private fun StatusText(message: Int) {
    Text(stringResource(message), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun RestorePreview(
    ticket: BackupRestoreTicket?, mode: RestoreMode, enabled: Boolean,
    onMode: (RestoreMode) -> Unit, onConfirm: () -> Unit,
) {
    Text(stringResource(R.string.backup_preview_title), style = MaterialTheme.typography.titleLarge)
    ticket?.prepared?.preview?.let { preview ->
        val date = remember(preview.createdAt) {
            DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault())
                .format(preview.createdAt)
        }
        val counts = preview.counts
        val conflicts = preview.conflicts
        Text(stringResource(R.string.backup_date, date))
        Text(stringResource(R.string.backup_counts, counts.watchlists, counts.symbols, counts.transactions,
            counts.plans, counts.alerts, counts.widgets))
        if (counts.unknownLedgerRows > 0) Text(stringResource(R.string.backup_unknown_rows, counts.unknownLedgerRows))
        Text(stringResource(R.string.backup_conflicts, conflicts.watchlists, conflicts.transactions,
            conflicts.plans, conflicts.alerts, conflicts.widgets))
        if (preview.detachedWidgets > 0) Text(stringResource(R.string.backup_detached_widgets, preview.detachedWidgets))
        if (preview.keptLocalWidgets > 0) Text(stringResource(R.string.backup_kept_widgets, preview.keptLocalWidgets))
    }
    Column(Modifier.selectableGroup()) {
        RestoreMode.entries.forEach { option ->
            val label = if (option == RestoreMode.REPLACE) R.string.backup_replace else R.string.backup_merge
            val checked = option == mode
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(
                    selected = checked, enabled = enabled, role = Role.RadioButton, onClick = { onMode(option) },
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RadioButton(selected = checked, onClick = null, enabled = enabled)
                Text(stringResource(label))
            }
        }
    }
    if (ticket != null) {
        Text(stringResource(if (mode == RestoreMode.REPLACE) R.string.backup_replace_hint else R.string.backup_merge_hint))
        Button(onClick = onConfirm, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.backup_confirm))
        }
    }
}

@Composable
private fun PassphraseDialog(
    creating: Boolean, busy: Boolean = false, error: Int? = null,
    onDismiss: () -> Unit, onSubmit: (CharArray) -> Unit,
) {
    val first = remember { TextFieldState() }
    val second = remember { TextFieldState() }
    fun clear() {
        first.edit { replace(0, length, "") }
        second.edit { replace(0, length, "") }
    }
    DisposableEffect(Unit) { onDispose { clear() } }
    val matches = !creating || first.text.contentEquals(second.text)
    val acceptable = if (creating) BackupEncryption.acceptablePassphrase(first.text) else first.text.isNotEmpty()
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(if (creating) R.string.backup_encrypt else R.string.backup_unlock)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PassphraseField(first, R.string.backup_passphrase, !busy)
                if (creating) {
                    Text(stringResource(R.string.backup_passphrase_minimum, BackupEncryption.MIN_PASSPHRASE_LENGTH))
                    PassphraseField(second, R.string.backup_repeat_passphrase, !busy)
                }
                if (!matches && second.text.isNotEmpty()) StatusText(R.string.backup_passphrases_mismatch)
                if (busy) StatusText(R.string.backup_working)
                error?.let { StatusText(it) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val text = first.text
                    val passphrase = CharArray(text.length) { text[it] }
                    clear()
                    onSubmit(passphrase)
                },
                enabled = !busy && matches && acceptable,
            ) { Text(stringResource(if (creating) R.string.backup_choose_destination else R.string.backup_unlock)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PassphraseField(state: TextFieldState, label: Int, enabled: Boolean) {
    val name = stringResource(label)
    Text(name)
    BasicSecureTextField(
        state = state,
        enabled = enabled,
        textObfuscationMode = TextObfuscationMode.Hidden,
        textStyle = MaterialTheme.typography.bodyLarge.merge(TextStyle(color = MaterialTheme.colorScheme.onSurface)),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = name },
        decorator = { inner ->
            Box(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small).padding(12.dp),
                contentAlignment = Alignment.CenterStart,
            ) { inner() }
        },
    )
}

private val TIME_FORMAT = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault())

@Composable
private fun AutoBackupSection(
    settings: Settings,
    enabled: Boolean,
    onFrequency: (AutoBackupFrequency) -> Unit,
    onPickFolder: () -> Unit,
    onBackupNow: () -> Unit,
) {
    Text(
        stringResource(R.string.backup_auto_title),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 8.dp),
    )
    Text(stringResource(R.string.backup_consent))
    Segmented(
        options = listOf(
            AutoBackupFrequency.OFF to stringResource(R.string.backup_auto_off),
            AutoBackupFrequency.DAILY to stringResource(R.string.backup_auto_daily),
            AutoBackupFrequency.WEEKLY to stringResource(R.string.backup_auto_weekly),
        ),
        selected = settings.autoBackup,
        onSelect = onFrequency,
        modifier = Modifier.fillMaxWidth(),
    )
    Text(
        stringResource(R.string.backup_auto_unencrypted),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    ValueRow(
        title = stringResource(R.string.backup_auto_folder),
        subtitle = settings.autoBackupFolder.ifBlank { stringResource(R.string.backup_auto_folder_none) },
        value = stringResource(R.string.backup_auto_choose),
        icon = R.drawable.ic_external,
        onClick = { if (enabled) onPickFolder() },
    )
    SectionCard {
        Text(
            when {
                settings.autoBackupLastAt <= 0L -> stringResource(R.string.backup_auto_never)
                settings.autoBackupLastOk -> stringResource(
                    R.string.backup_auto_last_ok, TIME_FORMAT.format(Instant.ofEpochMilli(settings.autoBackupLastAt)),
                )
                else -> stringResource(
                    R.string.backup_auto_last_failed, TIME_FORMAT.format(Instant.ofEpochMilli(settings.autoBackupLastAt)),
                )
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (settings.autoBackupLastAt > 0L && !settings.autoBackupLastOk) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (settings.autoBackupLastName.isNotBlank()) {
            Text(
                settings.autoBackupLastName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        OutlinedButton(
            onClick = onBackupNow,
            enabled = enabled && settings.autoBackupFolder.isNotBlank(),
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        ) { Text(stringResource(R.string.backup_auto_now)) }
    }
}

private fun backupError(failure: Exception): Int = when ((failure as? BackupException)?.problem) {
    BackupProblem.INVALID -> R.string.backup_invalid
    BackupProblem.VERSION -> R.string.backup_version_error
    BackupProblem.TOO_LARGE -> R.string.backup_size_error
    BackupProblem.AUTHENTICATION -> R.string.backup_auth_error
    BackupProblem.CHANGED -> R.string.backup_changed
    BackupProblem.WEAK_PASSPHRASE -> R.string.backup_invalid
    BackupProblem.PARTIAL_EXPORT -> R.string.backup_partial_export
    BackupProblem.STORAGE, null -> R.string.backup_io_error
}
