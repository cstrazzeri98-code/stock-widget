package io.github.sebytzr16.stockwidget.ui.transactions

import android.app.DatePickerDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.backup.Backup
import io.github.sebytzr16.stockwidget.core.backup.BackupException
import io.github.sebytzr16.stockwidget.core.backup.BackupProblem
import io.github.sebytzr16.stockwidget.core.backup.BackupRestoreTicket
import io.github.sebytzr16.stockwidget.core.backup.RestoreMode
import io.github.sebytzr16.stockwidget.core.ledger.CsvExport
import io.github.sebytzr16.stockwidget.core.ledger.CsvField
import io.github.sebytzr16.stockwidget.core.ledger.CsvImportPlan
import io.github.sebytzr16.stockwidget.core.ledger.CsvImportRow
import io.github.sebytzr16.stockwidget.core.ledger.CsvIssue
import io.github.sebytzr16.stockwidget.core.ledger.CsvMapping
import io.github.sebytzr16.stockwidget.core.ledger.CsvMappingRules
import io.github.sebytzr16.stockwidget.core.ledger.CsvProfile
import io.github.sebytzr16.stockwidget.core.ledger.CsvProfiles
import io.github.sebytzr16.stockwidget.core.ledger.CsvSource
import io.github.sebytzr16.stockwidget.core.ledger.CsvTable
import io.github.sebytzr16.stockwidget.core.ledger.CsvTables
import io.github.sebytzr16.stockwidget.core.ledger.DecimalStyle
import io.github.sebytzr16.stockwidget.core.ledger.ImportFile
import io.github.sebytzr16.stockwidget.core.ledger.Ledger
import io.github.sebytzr16.stockwidget.core.ledger.Transaction
import io.github.sebytzr16.stockwidget.core.ledger.TransactionSource
import io.github.sebytzr16.stockwidget.core.ledger.TransactionStatus
import io.github.sebytzr16.stockwidget.core.ledger.TransactionType
import io.github.sebytzr16.stockwidget.core.ledger.ledgerPositions
import io.github.sebytzr16.stockwidget.core.ledger.planImport
import io.github.sebytzr16.stockwidget.core.ledger.selection
import io.github.sebytzr16.stockwidget.repository
import io.github.sebytzr16.stockwidget.ui.AppViewModel
import io.github.sebytzr16.stockwidget.ui.components.AppIcon
import io.github.sebytzr16.stockwidget.ui.components.ContentMaxWidth
import io.github.sebytzr16.stockwidget.ui.components.RowDivider
import io.github.sebytzr16.stockwidget.ui.theme.LocalPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private data class ImportSession(
    val table: CsvTable,
    val mapping: CsvMapping,
    val style: DecimalStyle,
    val profile: CsvProfile,
    val plan: CsvImportPlan,
    val preset: CsvMapping,
    val ambiguousCost: Int?,
)

/** What the menu asked the document picker for, so the picked file is handled as that. */
private enum class ExportKind { TRANSACTIONS_CSV, HOLDINGS_CSV }

/** Broad MIME list: Android reports CSV as text, a spreadsheet or a generic binary file. */
private val IMPORT_MIME_TYPES = arrayOf(
    "text/*",
    "application/csv",
    "text/comma-separated-values",
    "application/vnd.ms-excel",
    "application/json",
    "application/octet-stream",
    "*/*",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionsScreen(vm: AppViewModel, initialSymbol: String?, onBack: () -> Unit) {
    val user by vm.user.collectAsStateWithLifecycle()
    val ledger by vm.ledger.collectAsStateWithLifecycle()
    val market by vm.market.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val transactions = ledger?.transactions.orEmpty()
    val readOnly = ledger == null || ledger?.isReadOnly == true
    val occurrenceLinkedIds = remember(ledger) {
        ledger?.occurrences.orEmpty().mapNotNullTo(hashSetOf()) { it.transactionId }
    }

    var symbolFilter by rememberSaveable(initialSymbol) { mutableStateOf(initialSymbol.orEmpty()) }
    var typeFilter by rememberSaveable { mutableStateOf<TransactionType?>(null) }
    var statusFilter by rememberSaveable { mutableStateOf<TransactionStatus?>(null) }
    var fromDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var toDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var editor by remember { mutableStateOf<EditorTarget?>(null) }
    var reverseTarget by remember { mutableStateOf<Transaction?>(null) }
    var deleteTarget by remember { mutableStateOf<Transaction?>(null) }
    var showMenu by remember { mutableStateOf(false) }
    var importSession by remember { mutableStateOf<ImportSession?>(null) }
    var pendingExport by remember { mutableStateOf<String?>(null) }
    var pendingExportKind by remember { mutableStateOf(ExportKind.TRANSACTIONS_CSV) }
    var backupTicket by remember { mutableStateOf<BackupRestoreTicket?>(null) }

    val zone = remember { ZoneId.systemDefault() }
    val filtered = remember(transactions, symbolFilter, typeFilter, statusFilter, fromDay, toDay) {
        val toExclusive = toDay?.let {
            Instant.ofEpochMilli(it).atZone(zone).toLocalDate().plusDays(1)
                .atStartOfDay(zone).toInstant().toEpochMilli()
        }
        transactions.filter { t ->
            (symbolFilter.isBlank() || t.symbol.contains(symbolFilter.trim(), ignoreCase = true)) &&
                (typeFilter == null || t.type == typeFilter) &&
                (statusFilter == null || t.status == statusFilter) &&
                (fromDay == null || t.tradeTime >= fromDay!!) &&
                (toExclusive == null || t.tradeTime < toExclusive)
        }.sortedByDescending { it.tradeTime }
    }

    val createDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val text = pendingExport
        val kind = pendingExportKind
        pendingExport = null
        if (uri == null || text == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                        ?: throw IOException("No output stream")
                }.isSuccess
            }
            val done = when (kind) {
                ExportKind.TRANSACTIONS_CSV -> R.string.msg_csv_exported
                ExportKind.HOLDINGS_CSV -> R.string.msg_holdings_exported
            }
            vm.message(if (ok) done else R.string.msg_csv_export_failed)
        }
    }

    val openDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        // Dedupe and reconcile need the real ledger; never build a plan against an empty one.
        val currentLedger = ledger
        if (currentLedger == null || currentLedger.isReadOnly) {
            vm.message(if (currentLedger == null) R.string.msg_ledger_unavailable else R.string.msg_ledger_read_only)
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val read = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IOException("No input stream")
                    if (bytes.size > 5_000_000) throw IOException("File too large")
                    bytes
                }.getOrNull()
            }
            if (read == null) {
                vm.message(R.string.msg_csv_import_failed)
                return@launch
            }
            // Detect from the content: a picked file may be a JSON backup or a delimited table,
            // whatever its name or MIME type says.
            val text = withContext(Dispatchers.Default) { ImportFile.decode(read) }
            when (withContext(Dispatchers.Default) { ImportFile.kind(text) }) {
                ImportFile.Kind.BACKUP -> {
                    val source = withContext(Dispatchers.IO) {
                        runCatching { Backup.decodeIfPlain(read) }.getOrNull()
                    }
                    if (source == null) {
                        // Either encrypted (needs the Backup screen to unlock) or not a backup.
                        vm.message(R.string.msg_backup_import_use_screen)
                        return@launch
                    }
                    backupTicket = withContext(Dispatchers.IO) {
                        runCatching { context.repository.previewBackup(source, RestoreMode.REPLACE) }.getOrNull()
                    }
                    if (backupTicket == null) {
                        vm.message(R.string.msg_backup_import_failed)
                    }
                }
                ImportFile.Kind.TABLE -> {
                    val table = withContext(Dispatchers.Default) { CsvTables.parse(text) }
                    if (table.headers.isEmpty()) {
                        vm.message(R.string.msg_csv_import_failed)
                        return@launch
                    }
                    val suggested = CsvMappingRules.suggest(table.headers)
                    val stored = CsvMappingRules.fromStored(user.settings.csvMapping, table.headers)
                    // Recognise a known product by its headers so the preview can name it and the
                    // preset's known columns can fix a generic keyword guess ("Gross Amount" is not
                    // a quantity). A later manual remap in the dialog overrides these.
                    val profile = CsvProfiles.detect(table.headers)
                    // Generic guesses, then the preset's defaults, then the user's saved overrides.
                    val ambiguousCost = CsvMappingRules.ambiguousCostColumn(table.headers, suggested, profile)
                    val preset = if (ambiguousCost == null) suggested else suggested.with(CsvField.COST, null)
                    val mapping = profile.mapping(preset, stored)
                    importSession = withContext(Dispatchers.Default) {
                        session(currentLedger, table, mapping, profile, profile.withColumns(preset), ambiguousCost)
                    }
                }
                ImportFile.Kind.UNKNOWN -> vm.message(R.string.msg_csv_import_failed)
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.transactions), style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        AppIcon(R.drawable.ic_back, stringResource(R.string.back), tint = MaterialTheme.colorScheme.onSurface)
                    }
                },
                actions = {
                    IconButton(onClick = {
                        editor = EditorTarget(initial = null, symbol = symbolFilter.trim())
                    }) {
                        AppIcon(R.drawable.ic_add, stringResource(R.string.add_transaction), tint = MaterialTheme.colorScheme.onSurface)
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            AppIcon(R.drawable.ic_more_vert, stringResource(R.string.transaction_actions), tint = MaterialTheme.colorScheme.onSurface)
                        }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.csv_import)) },
                                enabled = !readOnly,
                                onClick = {
                                    showMenu = false
                                    openDocument.launch(IMPORT_MIME_TYPES)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.csv_export)) },
                                onClick = {
                                    showMenu = false
                                    pendingExportKind = ExportKind.TRANSACTIONS_CSV
                                    pendingExport = CsvExport.encode(filtered)
                                    createDocument.launch(CsvExport.fileName())
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.csv_export_holdings)) },
                                onClick = {
                                    showMenu = false
                                    pendingExportKind = ExportKind.HOLDINGS_CSV
                                    pendingExport = CsvExport.encodeHoldings(
                                        ledger?.transactions?.let(::ledgerPositions).orEmpty(),
                                    )
                                    createDocument.launch(CsvExport.holdingsFileName())
                                },
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = ContentMaxWidth).fillMaxWidth()) {
                Filters(
                    symbol = symbolFilter,
                    onSymbol = { symbolFilter = it },
                    type = typeFilter,
                    onType = { typeFilter = it },
                    status = statusFilter,
                    onStatus = { statusFilter = it },
                    fromDay = fromDay,
                    toDay = toDay,
                    onFrom = { fromDay = it },
                    onTo = { toDay = it },
                    zone = zone,
                )
                RowDivider()
                if (filtered.isEmpty()) {
                    Text(
                        stringResource(R.string.no_transactions),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp),
                    )
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(filtered, key = { it.id }) { t ->
                            TransactionRow(
                                transaction = t,
                                canDeleteRecurring = t.id in occurrenceLinkedIds,
                                onEdit = { editor = EditorTarget(initial = t, symbol = t.symbol) },
                                onReverse = { reverseTarget = t },
                                onDelete = { deleteTarget = t },
                            )
                            RowDivider()
                        }
                    }
                }
            }
        }
    }

    editor?.let { target ->
        val symbol = target.initial?.symbol ?: target.symbol.ifBlank {
            user.holdings.keys.firstOrNull().orEmpty()
        }
        TransactionEditor(
            history = transactions.filter { it.symbol == symbol },
            initial = target.initial,
            defaultSymbol = symbol,
            defaultCurrency = target.initial?.currency
                ?: market.quotes[symbol]?.currency
                ?: user.settings.homeCurrency,
            readOnly = readOnly,
            onSave = { draft ->
                vm.saveTransaction(draft, target.initial?.id)
                editor = null
            },
            onDismiss = { editor = null },
        )
    }

    reverseTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { reverseTarget = null },
            title = { Text(stringResource(R.string.transaction_reverse_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.transaction_reverse_message,
                        target.symbol,
                        formatDateTime(target.tradeTime),
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.reverseTransaction(target.id)
                    reverseTarget = null
                }) { Text(stringResource(R.string.transaction_reverse), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { reverseTarget = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.transaction_delete_recurring_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.transaction_delete_recurring_message,
                        target.symbol,
                        formatDateTime(target.tradeTime),
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteRecurringTransaction(target.id)
                    deleteTarget = null
                }) { Text(stringResource(R.string.transaction_delete_recurring), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    importSession?.let { current ->
        ImportDialog(
            session = current,
            onMapping = { field, index ->
                val mapping = CsvMappingRules.assignColumn(current.mapping, field, index)
                val style = detectStyle(current.table, mapping)
                // Planning walks every row against the whole ledger, so keep it off the main thread.
                scope.launch {
                    val plan = withContext(Dispatchers.Default) {
                        ledger?.let { planImport(it, current.table, mapping, style, profile = current.profile) }
                            ?: current.plan
                    }
                    importSession = current.copy(mapping = mapping, style = style, plan = plan)
                }
            },
            onAssumedType = { assumed ->
                val profile = current.profile.copy(assumedType = assumed, typeIsKnown = true)
                scope.launch {
                    val plan = withContext(Dispatchers.Default) {
                        ledger?.let {
                            planImport(it, current.table, current.mapping, current.style, profile = profile)
                        } ?: current.plan
                    }
                    importSession = current.copy(profile = profile, plan = plan)
                }
            },
            onConfirm = { reconcileLines ->
                val chosen = current.plan.selection(reconcileLines)
                // Persist only the user's own remaps, not the preset defaults: those are re-applied
                // from the detected profile and would otherwise override a later file's preset.
                vm.updateSettings {
                    it.copy(csvMapping = current.mapping.overrides(current.preset).stored(current.table.headers))
                }
                vm.importTransactions(chosen.transactions, chosen.reconcileEstimateIds)
                importSession = null
            },
            onDismiss = { importSession = null },
        )
    }

    backupTicket?.let { ticket ->
        val counts = ticket.prepared.preview.counts
        AlertDialog(
            onDismissRequest = { backupTicket = null },
            title = { Text(stringResource(R.string.backup_import_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.backup_import_message,
                        counts.watchlists,
                        counts.symbols,
                        counts.transactions,
                        counts.plans,
                        counts.alerts,
                        counts.widgets,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val approved = ticket
                        backupTicket = null
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { context.repository.restoreBackup(approved) }
                                vm.message(R.string.backup_restored)
                            } catch (failure: BackupException) {
                                // Data changed since the preview: clear the stale ticket and ask again.
                                if (failure.problem == BackupProblem.CHANGED) {
                                    vm.message(R.string.backup_changed)
                                } else {
                                    vm.message(R.string.backup_io_error)
                                }
                            }
                        }
                    },
                ) { Text(stringResource(R.string.backup_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { backupTicket = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

private data class EditorTarget(val initial: Transaction?, val symbol: String)

private fun session(
    ledger: Ledger,
    table: CsvTable,
    mapping: CsvMapping,
    profile: CsvProfile,
    preset: CsvMapping,
    ambiguousCost: Int?,
): ImportSession {
    val style = detectStyle(table, mapping)
    return ImportSession(
        table = table,
        mapping = mapping,
        style = style,
        profile = profile,
        plan = planImport(ledger, table, mapping, style, profile = profile),
        preset = preset,
        ambiguousCost = ambiguousCost,
    )
}

private fun detectStyle(table: CsvTable, mapping: CsvMapping): DecimalStyle {
    val columns = listOf(CsvField.QUANTITY, CsvField.PRICE, CsvField.COST, CsvField.FEES, CsvField.FX)
        .mapNotNull { mapping.column(it) }
    val samples = table.rows.take(200).flatMap { row -> columns.mapNotNull { row.getOrNull(it) } }
    return CsvTables.detectDecimalStyle(samples)
}

@Composable
private fun Filters(
    symbol: String,
    onSymbol: (String) -> Unit,
    type: TransactionType?,
    onType: (TransactionType?) -> Unit,
    status: TransactionStatus?,
    onStatus: (TransactionStatus?) -> Unit,
    fromDay: Long?,
    toDay: Long?,
    onFrom: (Long?) -> Unit,
    onTo: (Long?) -> Unit,
    zone: ZoneId,
) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        OutlinedTextField(
            value = symbol,
            onValueChange = onSymbol,
            label = { Text(stringResource(R.string.filter_symbol)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OptionChip(
                label = stringResource(R.string.filter_type),
                value = if (type == null) stringResource(R.string.filter_all) else typeLabel(type),
                options = listOf(null to stringResource(R.string.filter_all)) +
                    TransactionType.entries.map { it to typeLabel(it) },
                onPick = onType,
            )
            OptionChip(
                label = stringResource(R.string.filter_status),
                value = if (status == null) stringResource(R.string.filter_all) else statusLabel(status),
                options = listOf(null to stringResource(R.string.filter_all)) +
                    TransactionStatus.entries.map { it to statusLabel(it) },
                onPick = onStatus,
            )
            DateChip(
                label = stringResource(R.string.filter_from),
                day = fromDay,
                zone = zone,
                onPick = onFrom,
            )
            DateChip(
                label = stringResource(R.string.filter_to),
                day = toDay,
                zone = zone,
                onPick = onTo,
            )
        }
    }
}

@Composable
private fun <T> OptionChip(
    label: String,
    value: String,
    options: List<Pair<T, String>>,
    onPick: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = false,
            onClick = { expanded = true },
            label = { Text("$label: $value", maxLines = 1) },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (option, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        expanded = false
                        onPick(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun DateChip(label: String, day: Long?, zone: ZoneId, onPick: (Long?) -> Unit) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val text = day?.let { DateTimeFormatter.ofPattern("d MMM yyyy").format(Instant.ofEpochMilli(it).atZone(zone)) }
        ?: stringResource(R.string.filter_any)
    Box {
        FilterChip(
            selected = day != null,
            onClick = { expanded = true },
            label = { Text("$label: $text", maxLines = 1) },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.filter_any)) },
                onClick = {
                    expanded = false
                    onPick(null)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.filter_choose_date)) },
                onClick = {
                    expanded = false
                    val initial = (day ?: System.currentTimeMillis()).let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
                    DatePickerDialog(
                        context,
                        { _, year, month, d ->
                            onPick(LocalDate.of(year, month + 1, d).atStartOfDay(zone).toInstant().toEpochMilli())
                        },
                        initial.year,
                        initial.monthValue - 1,
                        initial.dayOfMonth,
                    ).show()
                },
            )
        }
    }
}

@Composable
private fun TransactionRow(
    transaction: Transaction,
    canDeleteRecurring: Boolean,
    onEdit: () -> Unit,
    onReverse: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    // Corrections are generated entries and skipped rows no longer count; editing either would
    // break the correction chain, so the row offers neither action.
    val editable = transaction.type != TransactionType.CORRECTION && transaction.status != TransactionStatus.SKIPPED
    Row(
        Modifier.fillMaxWidth().clickable(enabled = editable) { onEdit() }.padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(typeLabel(transaction.type), style = MaterialTheme.typography.titleSmall)
                Text(transaction.symbol, style = MaterialTheme.typography.bodyMedium)
                if (transaction.status != TransactionStatus.CONFIRMED) {
                    Badge(statusLabel(transaction.status), MaterialTheme.colorScheme.secondaryContainer)
                }
                if (transaction.source != TransactionSource.MANUAL) {
                    Badge(sourceLabel(transaction.source), MaterialTheme.colorScheme.surfaceContainer)
                }
            }
            Text(
                formatDateTime(transaction.tradeTime),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(detail(transaction), style = MaterialTheme.typography.bodyMedium)
            val extras = buildList {
                if (transaction.currency.isNotBlank()) add(transaction.currency)
                if (transaction.fees.signum() != 0) {
                    add(stringResource(R.string.transaction_detail_fees, Fmt.money(transaction.fees.toDouble(), transaction.currency)))
                }
                transaction.fxRate?.let { add(stringResource(R.string.transaction_detail_fx, Fmt.plainDecimal(it))) }
            }
            if (extras.isNotEmpty()) {
                Text(
                    extras.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            transaction.note?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
        }
        if (editable || canDeleteRecurring) {
            Box {
                IconButton(onClick = { menu = true }) {
                    AppIcon(R.drawable.ic_more_vert, stringResource(R.string.transaction_actions))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (editable) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.edit)) },
                            onClick = {
                                menu = false
                                onEdit()
                            },
                        )
                        // A recurring row is deleted rather than reversed so its occurrence can
                        // return to the inbox instead of staying confirmed.
                        if (!canDeleteRecurring) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.transaction_reverse)) },
                                onClick = {
                                    menu = false
                                    onReverse()
                                },
                            )
                        }
                    }
                    if (canDeleteRecurring) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.transaction_delete_recurring)) },
                            onClick = {
                                menu = false
                                onDelete()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Badge(text: String, color: androidx.compose.ui.graphics.Color) {
    Surface(shape = RoundedCornerShape(8.dp), color = color) {
        Text(text, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

@Composable
private fun detail(t: Transaction): String = when (t.type) {
    TransactionType.BUY, TransactionType.SELL, TransactionType.OPENING_BALANCE ->
        stringResource(
            R.string.transaction_detail_trade,
            Fmt.available(t.quantity?.toDouble()) { Fmt.quantity(it) },
            Fmt.price(t.unitPrice?.toDouble(), t.currency),
        )
    TransactionType.DIVIDEND -> {
        val total = if (t.quantity != null && t.unitPrice != null) t.quantity * t.unitPrice else t.unitPrice
        Fmt.money(total?.toDouble(), t.currency)
    }
    TransactionType.FEE -> Fmt.money((t.unitPrice ?: t.fees).toDouble(), t.currency)
    TransactionType.SPLIT -> stringResource(
        R.string.transaction_detail_split,
        Fmt.available(t.quantity?.toDouble()) { Fmt.quantity(it) },
    )
    TransactionType.CORRECTION -> stringResource(R.string.transaction_detail_correction)
    TransactionType.POSITION_ADJUSTMENT -> stringResource(
        R.string.transaction_detail_adjustment,
        Fmt.available(t.quantity?.toDouble()) { Fmt.quantity(it) },
    )
}

@Composable
private fun ImportDialog(
    session: ImportSession,
    onMapping: (CsvField, Int?) -> Unit,
    onAssumedType: (TransactionType) -> Unit,
    onConfirm: (Set<Int>) -> Unit,
    onDismiss: () -> Unit,
) {
    // Matching estimates are proposed pre-checked, so confirming the import cannot leave the
    // estimate in place next to its confirmed copy (double counting).
    var reconcileLines by remember(session) { mutableStateOf(session.plan.defaultReconcileLines) }
    val importable = session.plan.importable
    val cost = session.ambiguousCost
    val needsCostChoice = cost != null && session.mapping.column(CsvField.COST) != cost &&
        session.mapping.column(CsvField.FEES) != cost
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(24.dp), color = LocalPalette.current.sheet, modifier = Modifier.fillMaxWidth().heightIn(max = 620.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.csv_preview_title), style = MaterialTheme.typography.titleLarge)
                if (session.plan.source != CsvSource.GENERIC) {
                    Text(
                        stringResource(R.string.csv_preview_source, csvSourceLabel(session.plan.source)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    stringResource(R.string.csv_preview_hint, session.table.delimiterName()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (session.plan.needsTypeConfirmation) {
                    TypeChoice(assumed = session.plan.assumedType ?: TransactionType.BUY, onPick = onAssumedType)
                }
                LazyColumn(Modifier.weight(1f, fill = false).padding(top = 8.dp)) {
                    if (needsCostChoice && cost != null) {
                        item {
                            Text(
                                stringResource(R.string.csv_cost_needed, session.table.headers[cost]),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Row {
                                TextButton(onClick = { onMapping(CsvField.COST, cost) }) {
                                    Text(stringResource(R.string.csv_field_cost))
                                }
                                TextButton(onClick = { onMapping(CsvField.FEES, cost) }) {
                                    Text(stringResource(R.string.csv_field_fees))
                                }
                            }
                        }
                    }
                    item {
                        Text(stringResource(R.string.csv_map_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(vertical = 4.dp))
                    }
                    items(CsvField.entries) { field ->
                        ColumnChoice(
                            field = field,
                            headers = session.table.headers,
                            selected = session.mapping.column(field),
                            onPick = { onMapping(field, it) },
                        )
                    }
                    item {
                        RowDivider()
                        Text(
                            stringResource(R.string.csv_preview_summary, importable.size, session.plan.rows.count { it.duplicate }),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                    items(session.plan.rows, key = { it.line }) { row ->
                        ImportRow(row = row, reconciled = row.line in reconcileLines, onReconcile = { checked ->
                            reconcileLines = if (checked) reconcileLines + row.line else reconcileLines - row.line
                        })
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    FilledTonalButton(
                        onClick = { onConfirm(reconcileLines) },
                        enabled = session.plan.canImport && !needsCostChoice,
                        modifier = Modifier.padding(start = 8.dp),
                    ) { Text(stringResource(R.string.csv_preview_confirm, importable.size)) }
                }
            }
        }
    }
}

/** Shown when a file has no type column the rows can decide: the user picks one type for all. */
@Composable
private fun TypeChoice(assumed: TransactionType, onPick: (TransactionType) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(
            stringResource(R.string.csv_type_needed),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        Box {
            FilterChip(
                selected = true,
                onClick = { expanded = true },
                label = { Text(typeLabel(assumed)) },
            )
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                TransactionType.entries.filter { it != TransactionType.CORRECTION }.forEach { type ->
                    DropdownMenuItem(
                        text = { Text(typeLabel(type)) },
                        onClick = {
                            expanded = false
                            onPick(type)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ColumnChoice(field: CsvField, headers: List<String>, selected: Int?, onPick: (Int?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(fieldLabel(field), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Box {
            TextButton(onClick = { expanded = true }) {
                Text(headers.getOrNull(selected ?: -1) ?: stringResource(R.string.csv_field_none))
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.csv_field_none)) },
                    onClick = {
                        expanded = false
                        onPick(null)
                    },
                )
                headers.forEachIndexed { index, header ->
                    DropdownMenuItem(
                        text = { Text(header.ifBlank { "#${index + 1}" }) },
                        onClick = {
                            expanded = false
                            onPick(index)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ImportRow(row: CsvImportRow, reconciled: Boolean, onReconcile: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(
            stringResource(
                R.string.csv_row_summary,
                row.line,
                row.draft?.symbol ?: Fmt.UNAVAILABLE,
                row.draft?.type?.let { typeLabel(it) } ?: Fmt.UNAVAILABLE,
                row.draft?.let { formatDateTime(it.tradeTime) } ?: Fmt.UNAVAILABLE,
            ),
            style = MaterialTheme.typography.bodySmall,
        )
        if (row.duplicate) {
            Text(stringResource(R.string.csv_row_duplicate), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
        }
        row.issues.forEach { issue ->
            Text(issueLabel(issue), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
        }
        row.reconcile?.let { estimate ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = reconciled, onCheckedChange = onReconcile)
                Text(
                    stringResource(
                        R.string.csv_row_reconcile,
                        typeLabel(estimate.type),
                        estimateAmount(estimate),
                        formatDateTime(estimate.tradeTime),
                    ),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun issueLabel(issue: CsvIssue): String = stringResource(
    when (issue) {
        CsvIssue.MISSING_SYMBOL -> R.string.csv_issue_symbol
        CsvIssue.UNKNOWN_TYPE -> R.string.csv_issue_type
        CsvIssue.BAD_DATE -> R.string.csv_issue_date
        CsvIssue.BAD_QUANTITY -> R.string.csv_issue_quantity
        CsvIssue.BAD_PRICE -> R.string.csv_issue_price
        CsvIssue.BAD_COST -> R.string.csv_issue_cost
        CsvIssue.BAD_FEES -> R.string.csv_issue_fees
        CsvIssue.BAD_FX -> R.string.csv_issue_fx
        CsvIssue.MISSING_AMOUNT -> R.string.csv_issue_amount
        CsvIssue.UNSUPPORTED_STATUS -> R.string.csv_issue_status
        CsvIssue.IGNORED_ACTION -> R.string.csv_issue_ignored
    },
)

/** The estimate total shown next to the reconcile checkbox, "—" when unknown. */
private fun estimateAmount(t: Transaction): String {
    val total = when {
        t.quantity != null && t.unitPrice != null -> t.quantity * t.unitPrice
        t.unitPrice != null -> t.unitPrice
        t.fees.signum() != 0 -> t.fees
        else -> null
    }
    return Fmt.money(total?.toDouble(), t.currency)
}

@Composable
private fun fieldLabel(field: CsvField): String = stringResource(
    when (field) {
        CsvField.DATE -> R.string.csv_field_date
        CsvField.SYMBOL -> R.string.csv_field_symbol
        CsvField.TYPE -> R.string.csv_field_type
        CsvField.QUANTITY -> R.string.csv_field_quantity
        CsvField.PRICE -> R.string.csv_field_price
        CsvField.COST -> R.string.csv_field_cost
        CsvField.CURRENCY -> R.string.csv_field_currency
        CsvField.FEES -> R.string.csv_field_fees
        CsvField.FX -> R.string.csv_field_fx
        CsvField.NOTE -> R.string.csv_field_note
        CsvField.STATUS -> R.string.csv_field_status
        CsvField.EXCHANGE -> R.string.csv_field_exchange
    },
)

@Composable
private fun csvSourceLabel(source: CsvSource): String = stringResource(
    when (source) {
        CsvSource.GENERIC -> R.string.csv_source_generic
        CsvSource.STOCK_WIDGET -> R.string.csv_source_stock_widget
        CsvSource.WEALTHSIMPLE_HOLDINGS, CsvSource.WEALTHSIMPLE_ACTIVITY -> R.string.csv_source_wealthsimple
        CsvSource.QUESTRADE -> R.string.csv_source_questrade
        CsvSource.INTERACTIVE_BROKERS -> R.string.csv_source_interactive_brokers
        CsvSource.TD_DIRECT_INVESTING -> R.string.csv_source_td_direct_investing
        CsvSource.RBC_DIRECT_INVESTING -> R.string.csv_source_rbc_direct_investing
        CsvSource.YAHOO_PORTFOLIO -> R.string.csv_source_yahoo_portfolio
    },
)

@Composable
private fun typeLabel(type: TransactionType): String = stringResource(
    when (type) {
        TransactionType.BUY -> R.string.transaction_type_buy
        TransactionType.SELL -> R.string.transaction_type_sell
        TransactionType.DIVIDEND -> R.string.transaction_type_dividend
        TransactionType.FEE -> R.string.transaction_type_fee
        TransactionType.SPLIT -> R.string.transaction_type_split
        TransactionType.OPENING_BALANCE -> R.string.transaction_type_opening
        TransactionType.CORRECTION -> R.string.transaction_type_correction
        TransactionType.POSITION_ADJUSTMENT -> R.string.transaction_type_adjustment
    },
)

@Composable
private fun statusLabel(status: TransactionStatus): String = stringResource(
    when (status) {
        TransactionStatus.CONFIRMED -> R.string.transaction_status_confirmed
        TransactionStatus.ESTIMATED -> R.string.transaction_status_estimated
        TransactionStatus.PENDING -> R.string.transaction_status_pending
        TransactionStatus.SKIPPED -> R.string.transaction_status_skipped
    },
)

@Composable
private fun sourceLabel(source: TransactionSource): String = stringResource(
    when (source) {
        TransactionSource.MANUAL -> R.string.transaction_source_manual
        TransactionSource.ESTIMATED -> R.string.transaction_source_estimated
        TransactionSource.IMPORTED -> R.string.transaction_source_imported
        TransactionSource.MIGRATED -> R.string.transaction_source_migrated
        TransactionSource.DRIP -> R.string.transaction_source_drip
    },
)

private fun formatDateTime(millis: Long): String =
    DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.getDefault())
        .format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

private fun CsvTable.delimiterName(): String = when (delimiter) {
    '\t' -> "tab"
    ';' -> "semicolon"
    else -> "comma"
}
