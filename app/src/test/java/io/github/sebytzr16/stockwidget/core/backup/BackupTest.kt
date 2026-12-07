package io.github.sebytzr16.stockwidget.core.backup

import io.github.sebytzr16.stockwidget.core.AutoBackupFrequency
import io.github.sebytzr16.stockwidget.core.Codec
import io.github.sebytzr16.stockwidget.core.FileStore
import io.github.sebytzr16.stockwidget.core.Holding
import io.github.sebytzr16.stockwidget.core.Settings
import io.github.sebytzr16.stockwidget.core.UserData
import io.github.sebytzr16.stockwidget.core.WatchItem
import io.github.sebytzr16.stockwidget.core.Watchlist
import io.github.sebytzr16.stockwidget.core.ledger.Ledger
import io.github.sebytzr16.stockwidget.core.ledger.LedgerCodec
import io.github.sebytzr16.stockwidget.core.ledger.Cadence
import io.github.sebytzr16.stockwidget.core.ledger.HolidayPolicy
import io.github.sebytzr16.stockwidget.core.ledger.RecurringPlan
import io.github.sebytzr16.stockwidget.core.ledger.Transaction
import io.github.sebytzr16.stockwidget.core.ledger.TransactionType
import io.github.sebytzr16.stockwidget.core.widget.WidgetConfig
import io.github.sebytzr16.stockwidget.core.widget.WidgetKind
import io.github.sebytzr16.stockwidget.core.widget.withWidgetConfig
import io.github.sebytzr16.stockwidget.ui.backup.ExportDestination
import io.github.sebytzr16.stockwidget.ui.backup.writeBackupDocument
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.io.File
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Base64
import javax.xml.parsers.DocumentBuilderFactory

class BackupTest {
    @get:Rule val temp = TemporaryFolder()
    private val now = Instant.parse("2026-11-28T10:00:00Z")
    private val rawRow = """ { "id": "future", "type": "FUTURE_EVENT", "exact": 1.2300, "metadata": ["a,b", {"nested":true}] } """
    private val empty = snapshot()

    @Test fun mergeKeepsUnsupportedAlertsAndLocalRulesWinIdConflicts() {
        val current = Codec.decodeUser(
            """{"alerts":[{"id":1,"s":"AAPL","k":"ABOVE","v":200},{"id":2,"s":"AAPL","k":"FUTURE","v":10}]}""",
        )
        val incoming = Codec.decodeUser(
            """{"alerts":[{"id":1,"s":"MSFT","k":"FUTURE","v":20},{"id":2,"s":"MSFT","k":"BELOW","v":300},{"id":3,"s":"MSFT","k":"FUTURE","v":30}]}""",
        )
        val merged = mergeBackupUsers(current, incoming)
        // Local rules win id conflicts: the incoming BELOW rule (id 2 clashed with a local unknown
        // rule) is imported under a fresh id, and the local ABOVE rule is untouched.
        assertEquals(current.alerts.single(), merged.alerts.first())
        assertEquals(listOf("AAPL", "MSFT"), merged.alerts.map { it.symbol })
        assertEquals(merged.alerts.size, merged.alerts.map { it.id }.distinct().size)
        assertEquals(current.unknownAlerts + incoming.unknownAlerts, merged.unknownAlerts)
        assertEquals(merged.unknownAlerts, Codec.decodeUser(Codec.encodeUser(merged)).unknownAlerts)
    }

    @Test fun roundTripKeepsRawLedgerAndWidgetConfigs() {
        val installed = WidgetConfig.create(10, WidgetKind.SINGLE)
        val missing = WidgetConfig.create(20, WidgetKind.TWO)
        val future = """{"v":999,"extra":"future widget"}"""
        val user = UserData(widgetConfigs = mapOf(10 to installed, 20 to missing), widgetConfigsRaw = mapOf(30 to future))
        val ledger = """{"version":1,"transactions":[$rawRow],"plans":[],"occurrences":[]}"""
        val source = BackupBundle(now, "1.0", BackupSnapshot(Codec.encodeUser(user), ledger))

        val bytes = Backup.encode(source)
        assertFalse(JSONObject(bytes.toString(Charsets.UTF_8)).has("market"))
        val decoded = Backup.decode(bytes)
        assertEquals(now, decoded.createdAt)
        assertEquals(ledger, decoded.snapshot.ledgerJson)
        val result = Backup.prepare(decoded, empty, RestoreMode.REPLACE)
        assertEquals(ledger, result.snapshot.ledgerJson)
        assertEquals(rawRow, result.ledger.rawRows.transactions.single().json)
        assertEquals(0, result.preview.counts.transactions)
        assertEquals(1, result.preview.counts.unknownLedgerRows)
        assertEquals(3, result.preview.counts.widgets)
        assertEquals(3, result.preview.detachedWidgets)
        val restored = Codec.decodeUser(result.snapshot.userJson)
        assertTrue(restored.widgetConfigs.isEmpty())
        assertEquals(setOf(10, 20, 30), restored.detachedWidgetIds)
        assertEquals(JSONObject(future).getString("extra"), JSONObject(restored.widgetConfigsRaw.getValue(30)).getString("extra"))
        val rebound = remapBackupWidgets(restored, intArrayOf(10, 20, 30), intArrayOf(110, 120, 130),
            mapOf(110 to WidgetKind.TWO, 120 to WidgetKind.TWO, 130 to WidgetKind.CHART))
        assertEquals(mapOf(120 to missing.copy(appWidgetId = 120)), rebound.widgetConfigs)
        assertEquals(setOf(10, 30), rebound.detachedWidgetIds)
    }

    @Test fun rejectsUnsupportedVersionsAndMalformedSchema() {
        val plain = Backup.encode(bundle()).toString(Charsets.UTF_8)
        assertProblem(BackupProblem.VERSION) { Backup.decode(plain.replace("\"version\":1", "\"version\":42").toByteArray()) }
        assertProblem(BackupProblem.VERSION) {
            Backup.decode(JSONObject(plain).apply { getJSONObject("ledger").put("version", 2) }.toString().toByteArray())
        }
        assertProblem(BackupProblem.INVALID) { Backup.decode(JSONObject(plain).put("user", JSONObject()).toString().toByteArray()) }
        assertProblem(BackupProblem.INVALID) { Backup.decode(JSONObject(plain).put("ledger", "[]").toString().toByteArray()) }
        assertProblem(BackupProblem.INVALID) { Backup.decode((plain + " {}").toByteArray()) }
        assertProblem(BackupProblem.INVALID) { Backup.decode((plain + '\u0000').toByteArray()) }
        assertProblem(BackupProblem.TOO_LARGE) { Backup.read(ByteArray(Backup.MAX_BYTES + 1).inputStream()) }
        val nested = "[".repeat(100) + "0" + "]".repeat(100)
        assertProblem(BackupProblem.INVALID) { Backup.decode(plain.dropLast(1).plus(",\"extra\":$nested}").toByteArray()) }
        val unsafeTrade = buy("extreme", "AAPL").copy(quantity = BigDecimal("1e-100000000"))
        val unsafe = bundle().copy(snapshot = snapshot(transactions = listOf(unsafeTrade)))
        assertProblem(BackupProblem.INVALID) { Backup.decode(Backup.encode(unsafe)) }
    }

    @Test fun mergeDedupesTransactionsByIdAndUnionsWatchlists() {
        val local = snapshot(user("AAPL"), listOf(buy("same", "AAPL")))
        val importedLedger = JSONObject(snapshot(user("MSFT"), listOf(buy("same", "MSFT"), buy("new", "MSFT"))).ledgerJson)
        val ledgerJson = importedLedger.toString().replace("\"transactions\":[", "\"transactions\":[$rawRow,")
        val imported = BackupBundle(now, "1.0", BackupSnapshot(Codec.encodeUser(user("MSFT")), ledgerJson))

        val result = Backup.prepare(imported, local, RestoreMode.MERGE)
        assertEquals(listOf("same", "new"), result.ledger.transactions.map { it.id })
        assertEquals("AAPL", result.ledger.transactions.first().symbol)
        assertEquals(rawRow, result.ledger.rawRows.transactions.single().json)
        assertEquals(listOf("AAPL", "MSFT"), result.user.watchlists.single().symbols)
        assertEquals(1, result.preview.conflicts.transactions)
        assertEquals(1, result.preview.conflicts.watchlists)
    }

    @Test fun failureAfterFirstMoveLeavesBothFilesAndMarketUntouched() {
        val dir = temp.newFolder()
        val old = snapshot(user("AAPL"), listOf(buy("old", "AAPL")))
        val updated = snapshot(user("MSFT"), listOf(buy("new", "MSFT")))
        val user = dir.resolve("user.json").apply { writeText(old.userJson) }
        val ledger = dir.resolve("ledger.json").apply { writeText(old.ledgerJson) }
        val current = snapshot(user("GOOG"), listOf(buy("unsaved", "GOOG")))
        val market = dir.resolve("market.json").apply { writeText("market cache") }
        val files = BackupFiles(dir, syncDirectory = {}) { staged, target ->
            if (target.fileName.toString() == "ledger.json") throw IOException("Injected second move failure")
            Files.move(staged, target, ATOMIC_MOVE, REPLACE_EXISTING)
        }

        assertThrows(IOException::class.java) { files.restore(updated, current, now.toEpochMilli()) }
        assertEquals(old.userJson, user.readText())
        assertEquals(old.ledgerJson, ledger.readText())
        assertEquals("market cache", market.readText())
        assertFalse(files.hasPendingRestore())
        assertEquals(current.userJson, dir.resolve("user.pre-restore-${now.toEpochMilli()}.json").readText())
        assertEquals(current.ledgerJson, dir.resolve("ledger.pre-restore-${now.toEpochMilli()}.json").readText())
    }

    @Test fun startupRollsBackInterruptedRestoreAndSuccessfulRetryCommitsBothFiles() {
        val dir = temp.newFolder()
        val old = snapshot(user("AAPL"), listOf(buy("old", "AAPL")))
        val updated = snapshot(user("MSFT"), listOf(buy("new", "MSFT")))
        dir.resolve("user.json").writeText(updated.userJson)
        dir.resolve("ledger.json").writeText(old.ledgerJson)
        dir.resolve("restore-123-user.json.rollback").writeText(old.userJson)
        dir.resolve("restore-123-ledger.json.rollback").writeText(old.ledgerJson)
        dir.resolve("restore.pending").writeText("2 123 1 1")

        val files = BackupFiles(dir, syncDirectory = {})
        files.recover()
        val store = FileStore(dir)
        assertEquals("AAPL", store.loadUser().items.single().symbol)
        assertEquals("old", store.loadLedger().ledger!!.transactions.single().id)
        files.restore(updated, old)
        assertEquals("MSFT", store.loadUser().items.single().symbol)
        assertEquals("new", store.loadLedger().ledger!!.transactions.single().id)
    }

    @Test fun failureDuringFirstRestoreKeepsPreviouslyAbsentFilesAbsent() {
        val dir = temp.newFolder()
        val files = BackupFiles(dir, syncDirectory = {}) { staged, target ->
            if (target.fileName.toString() == "ledger.json") throw IOException("Injected second move failure")
            Files.move(staged, target, ATOMIC_MOVE, REPLACE_EXISTING)
        }
        val updated = snapshot(user("MSFT"), listOf(buy("new", "MSFT")))

        assertThrows(IOException::class.java) { files.restore(updated, empty, now.toEpochMilli()) }
        assertFalse(dir.resolve("user.json").exists())
        assertFalse(dir.resolve("ledger.json").exists())
        assertFalse(files.hasPendingRestore())
        assertEquals(empty.ledgerJson, dir.resolve("ledger.pre-restore-${now.toEpochMilli()}.json").readText())
    }

    @Test fun encryptionUsesFreshSaltAndIvAndClearsPassphrases() {
        val passphrase = "exclusive passphrase".toCharArray()
        val first = Backup.encode(bundle(), passphrase)
        val second = Backup.encode(bundle(), "exclusive passphrase".toCharArray())
        assertTrue(Backup.isEncrypted(first))
        assertArrayEquals(CharArray(passphrase.size), passphrase)
        val left = JSONObject(first.toString(Charsets.UTF_8))
        val right = JSONObject(second.toString(Charsets.UTF_8))
        val decoder = Base64.getDecoder()
        assertEquals(16, decoder.decode(left.getString("salt")).size)
        assertEquals(12, decoder.decode(left.getString("iv")).size)
        assertEquals(2, left.getInt("v"))
        assertTrue(left.getInt("iter") >= 600_000)
        assertNotEquals(left.getString("salt"), right.getString("salt"))
        assertNotEquals(left.getString("iv"), right.getString("iv"))
        val correct = "exclusive passphrase".toCharArray()
        // Exports drop the device-local auto-backup keys, so the round trip equals the stripped file.
        val expected = bundle().copy(snapshot = empty.copy(userJson = Backup.stripDeviceLocal(empty.userJson)))
        assertEquals(expected, Backup.decode(first, correct))
        assertArrayEquals(CharArray(correct.size), correct)
    }

    @Test fun wrongPassphraseAndTamperedCiphertextAreRejected() {
        val bytes = Backup.encode(bundle(), "correct horse battery".toCharArray())
        val wrong = "wrong".toCharArray()
        assertProblem(BackupProblem.AUTHENTICATION) { Backup.decode(bytes, wrong) }
        assertArrayEquals(CharArray(wrong.size), wrong)

        val envelope = JSONObject(bytes.toString(Charsets.UTF_8))
        val ciphertext = Base64.getDecoder().decode(envelope.getString("ct"))
        ciphertext[ciphertext.lastIndex] = (ciphertext.last().toInt() xor 1).toByte()
        envelope.put("ct", Base64.getEncoder().encodeToString(ciphertext))
        assertProblem(BackupProblem.AUTHENTICATION) { Backup.decode(envelope.toString().toByteArray(), "correct horse battery".toCharArray()) }
    }

    @Test fun strictParserRejectsAndroidCommentsAndNestedDuplicateKeys() {
        val plain = Backup.encode(bundle()).toString(Charsets.UTF_8)
        val nesting = "[".repeat(100) + "0" + "]".repeat(100)
        val closers = "]".repeat(100)
        // Android JSONTokener ignores the fake closers in all three comment forms.
        for (comment in listOf("/*$closers*/", "//$closers\n", "#$closers\n")) {
            val input = plain.dropLast(1) + ",\"extra\":$comment$nesting}"
            assertProblem(BackupProblem.INVALID) { Backup.decode(input.toByteArray()) }
        }
        val duplicate = plain.dropLast(1) + ""","extra":{"x":1,"\u0078":2}}"""
        assertProblem(BackupProblem.INVALID) { Backup.decode(duplicate.toByteArray()) }
    }

    @Test fun capsFieldsTokensRowsAndMergedRows() {
        val plain = Backup.encode(bundle()).toString(Charsets.UTF_8)
        val crowded = List(10_001) { "0" }.joinToString(",", "[", "]")
        val tenThousand = List(10_000) { "0" }.joinToString(",", "[", "]")
        val tokenHeavy = List(26) { tenThousand }.joinToString(",", "[", "]")
        for (value in listOf(JSONObject.quote("x".repeat(65_537)), crowded, tokenHeavy)) {
            assertProblem(BackupProblem.TOO_LARGE) {
                Backup.decode((plain.dropLast(1) + ",\"extra\":$value}").toByteArray())
            }
        }
        fun ledger(prefix: String) = (1..5_001).joinToString(",", """{"version":1,"transactions":[""", "]}") {
            """{"type":"FUTURE_EVENT","id":"$prefix$it"}"""
        }
        val local = empty.copy(ledgerJson = ledger("local"))
        val incoming = bundle().copy(snapshot = empty.copy(ledgerJson = ledger("incoming")))
        assertProblem(BackupProblem.TOO_LARGE) { Backup.prepare(incoming, local, RestoreMode.MERGE) }
    }

    @Test fun rejectsMalformedKnownTradesAndDuplicateIds() {
        val invalidKnown = """{"id":"known","type":"BUY"}"""
        val valid = JSONObject(snapshot(transactions = listOf(buy("same", "AAPL"))).ledgerJson)
            .getJSONArray("transactions").getJSONObject(0).toString()
        val future = """{"id":"same","type":"FUTURE_EVENT"}"""
        for (rows in listOf(invalidKnown, "$valid,$valid", "$valid,$future")) {
            val ledger = """{"version":1,"transactions":[$rows]}"""
            val input = bundle().copy(snapshot = empty.copy(ledgerJson = ledger))
            assertProblem(BackupProblem.INVALID) { Backup.decode(Backup.encode(input)) }
        }
    }

    @Test fun restoreSyncsRollbackJournalLivePairAndJournalRemovalInOrder() {
        val dir = temp.newFolder()
        val old = snapshot(user("AAPL"), listOf(buy("old", "AAPL")))
        val updated = snapshot(user("MSFT"), listOf(buy("new", "MSFT")))
        val user = dir.resolve("user.json").apply { writeText(old.userJson) }
        val ledger = dir.resolve("ledger.json").apply { writeText(old.ledgerJson) }
        val journal = dir.resolve("restore.pending")
        val events = mutableListOf<Triple<Boolean, String, String>>()
        val files = BackupFiles(dir, syncDirectory = {
            if (events.isEmpty()) {
                assertEquals(old.userJson, dir.resolve("restore-123-user.json.rollback").readText())
                assertEquals(old.ledgerJson, dir.resolve("restore-123-ledger.json.rollback").readText())
            }
            events += Triple(journal.exists(), user.readText(), ledger.readText())
        })
        files.restore(updated, empty, 123)
        assertEquals(listOf(
            Triple(false, old.userJson, old.ledgerJson),
            Triple(true, old.userJson, old.ledgerJson),
            Triple(true, updated.userJson, updated.ledgerJson),
            Triple(false, updated.userJson, updated.ledgerJson),
        ), events)
    }

    @Test fun mergeKeepsLocalDripChoiceButImportsItForNewHoldings() {
        fun holding() = Holding(shares = 1.0, avgCost = 10.0)
        // Locally AAPL exists with DRIP off; the backup chose DRIP on for AAPL and MSFT.
        val local = snapshot(UserData(holdings = mapOf("AAPL" to holding())))
        val incomingUser = UserData(
            holdings = mapOf("AAPL" to holding(), "MSFT" to holding()),
            dripSymbols = setOf("AAPL", "MSFT"),
        )
        val result = Backup.prepare(bundle().copy(snapshot = snapshot(incomingUser)), local, RestoreMode.MERGE)
        // AAPL keeps the local (off) choice; MSFT, being new, brings its DRIP setting in.
        assertEquals(setOf("MSFT"), result.user.dripSymbols)
    }

    @Test fun mergedDripChoiceIsNotReenabledFromTheBackupOnReload() {
        fun holding() = Holding(shares = 1.0, avgCost = 10.0)
        // Locally AAPL is off; the backup chose DRIP on for the same holding, so the merge keeps none.
        val local = snapshot(UserData(holdings = mapOf("AAPL" to holding())))
        val incomingUser = UserData(holdings = mapOf("AAPL" to holding()), dripSymbols = setOf("AAPL"))
        val result = Backup.prepare(bundle().copy(snapshot = snapshot(incomingUser)), local, RestoreMode.MERGE)
        assertTrue(result.user.dripSymbols.isEmpty())
        // The persisted snapshot must agree, or a restart would re-enable AAPL's reinvestment.
        assertTrue(Codec.decodeUser(result.snapshot.userJson).dripSymbols.isEmpty())
    }

    @Test fun unknownSourceRowIsKeptRawInsteadOfFailingTheRestore() {
        val row = """{"id":"future","symbol":"AAPL","type":"BUY","tradeTime":1,"quantity":"1","unitPrice":"10",""" +
            """"currency":"USD","fees":"0","source":"FUTURE","status":"CONFIRMED"}"""
        val ledger = """{"version":1,"transactions":[$row],"plans":[],"occurrences":[]}"""
        val source = bundle().copy(snapshot = BackupSnapshot(Codec.encodeUser(UserData()), ledger))
        val result = Backup.prepare(source, empty, RestoreMode.REPLACE)
        assertEquals(1, result.preview.counts.unknownLedgerRows)
        assertEquals(row, result.ledger.rawRows.transactions.single().json)
    }

    @Test fun widgetMergeKeepsLocalBindingAndPreservesCollidingImportDetached() {
        val local = WidgetConfig.create(10, WidgetKind.SINGLE)
        val imported = WidgetConfig.create(10, WidgetKind.TWO)
        val source = bundle().copy(snapshot = snapshot(UserData(widgetConfigs = mapOf(10 to imported))))
        val result = Backup.prepare(source, snapshot(UserData(widgetConfigs = mapOf(10 to local))), RestoreMode.MERGE)
        assertEquals(mapOf(10 to local), result.user.widgetConfigs)
        val detached = result.user.detachedWidgetIds.single()
        assertNotEquals(10, detached)
        assertEquals("TWO", JSONObject(result.user.widgetConfigsRaw.getValue(detached)).getString("k"))
    }

    @Test fun configuringAReusedWidgetIdKeepsImportedConfigDetached() {
        val imported = WidgetConfig.create(10, WidgetKind.TWO)
        val source = bundle().copy(snapshot = snapshot(UserData(widgetConfigs = mapOf(10 to imported))))
        val restored = Backup.prepare(source, empty, RestoreMode.REPLACE).user
        val created = WidgetConfig.create(10, WidgetKind.SINGLE)
        val user = restored.withWidgetConfig(created)
        val detached = user.detachedWidgetIds.single()
        assertEquals(created, user.widgetConfigs[10])
        assertNotEquals(10, detached)
        assertEquals(restored.widgetConfigsRaw[10], user.widgetConfigsRaw[detached])
    }

    @Test fun writeFailureSignalsProviderAndAttemptsToDeletePartialDocument() {
        val events = mutableListOf<String>()
        fun attempt(deleteSucceeds: Boolean) = writeBackupDocument(byteArrayOf(1), open = {
            object : ExportDestination {
                override fun write(contents: ByteArray) {
                    events += "write"
                    throw IOException()
                }
                override fun signalFailure() { events += "signal" }
                override fun close() { events += "close" }
            }
        }, delete = {
            events += "delete"
            deleteSucceeds
        })
        assertProblem(BackupProblem.PARTIAL_EXPORT) { attempt(false) }
        assertEquals(listOf("write", "signal", "close", "delete"), events)
        assertFalse(assertThrows(IOException::class.java) { attempt(true) } is BackupException)
    }

    @Test fun androidCloudBackupRequiresEncryptionAndBackupAllowlistsKeepFinancialFiles() {
        val resourceRoot = listOf(File("src/main/res/xml"), File("app/src/main/res/xml")).first { it.isDirectory }
        fun xml(name: String) = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(resourceRoot.resolve(name)).documentElement
        val modern = xml("data_extraction_rules.xml")
        val cloud = modern.getElementsByTagName("cloud-backup").item(0) as org.w3c.dom.Element
        val transfer = modern.getElementsByTagName("device-transfer").item(0) as org.w3c.dom.Element
        assertEquals("true", cloud.getAttribute("disableIfNoEncryptionCapabilities"))
        for (rule in listOf(cloud, transfer, xml("backup_rules.xml"))) {
            val includes = rule.getElementsByTagName("include")
            assertEquals(setOf("data/user.json", "data/ledger.json"), (0 until includes.length).map {
                (includes.item(it) as org.w3c.dom.Element).getAttribute("path")
            }.toSet())
        }
    }

    @Test fun encryptionRejectsShortOrSpacePaddedPassphrases() {
        val short = " x              ".toCharArray()
        assertProblem(BackupProblem.WEAK_PASSPHRASE) { Backup.encode(bundle(), short) }
        assertArrayEquals(CharArray(short.size), short)
        assertTrue(BackupEncryption.acceptablePassphrase("123456789012345"))
    }

    @Test fun encryptedV2RejectsHeaderTamperingIncludingEquivalentSaltEncoding() {
        val encoded = Backup.encode(bundle(), "correct horse battery".toCharArray()).toString(Charsets.UTF_8)
        fun tamper(key: String, value: Any, problem: BackupProblem) {
            val tampered = JSONObject(encoded).put(key, value).toString().toByteArray()
            assertProblem(problem) { Backup.decode(tampered, "correct horse battery".toCharArray()) }
        }
        tamper("format", "other", BackupProblem.INVALID)
        tamper("v", 1, BackupProblem.VERSION)
        tamper("kdf", "other", BackupProblem.INVALID)
        tamper("iter", 600_001, BackupProblem.AUTHENTICATION)
        val salt = JSONObject(encoded).getString("salt")
        tamper("salt", salt.trimEnd('='), BackupProblem.AUTHENTICATION)
    }

    @Test fun replaceKeepsLocalConfigsOfLiveWidgetsAndDetachesTheBackupEntry() {
        val local = WidgetConfig.create(10, WidgetKind.SINGLE)
        val imported = WidgetConfig.create(10, WidgetKind.TWO)
        val other = WidgetConfig.create(11, WidgetKind.LIST)
        val source = bundle().copy(snapshot = snapshot(UserData(widgetConfigs = mapOf(10 to imported, 11 to other))))
        val current = snapshot(UserData(
            widgetConfigs = mapOf(10 to local),
            widgetConfigsRaw = mapOf(12 to """{"v":99,"k":"FUTURE"}"""),
        ))
        val result = Backup.prepare(source, current, RestoreMode.REPLACE, liveWidgetIds = setOf(10, 12, 99))
        assertEquals(mapOf(10 to local), result.user.widgetConfigs)
        assertEquals(2, result.preview.keptLocalWidgets)
        assertEquals("""{"v":99,"k":"FUTURE"}""", result.user.widgetConfigsRaw[12])
        assertFalse(12 in result.user.detachedWidgetIds)
        assertTrue(11 in result.user.detachedWidgetIds)
        val alias = result.user.detachedWidgetIds.single { it < 0 }
        assertEquals("TWO", JSONObject(result.user.widgetConfigsRaw.getValue(alias)).getString("k"))
        // Widgets that are not live keep the old behaviour: everything detached.
        val none = Backup.prepare(source, current, RestoreMode.REPLACE, liveWidgetIds = emptySet())
        assertTrue(none.user.widgetConfigs.isEmpty())
        assertEquals(0, none.preview.keptLocalWidgets)
    }

    @Test fun restoreKeepsLocalPrivacySettings() {
        val local = Settings(appLockEnabled = true, hideAppContent = false)
        val imported = Settings(appLockEnabled = false, hideAppContent = true)
        val current = snapshot(UserData(settings = local))
        val source = bundle().copy(snapshot = snapshot(UserData(settings = imported)))
        for (mode in RestoreMode.entries) {
            val restored = Backup.prepare(source, current, mode)
            assertEquals(local, restored.user.settings)
            assertEquals(local, Codec.decodeUser(restored.snapshot.userJson).settings)
        }
    }

    @Test fun restoreUsesImportedPrivacyWhenLocalSettingsWereUnavailable() {
        val imported = Settings(appLockEnabled = true, hideAppContent = true)
        val source = bundle().copy(snapshot = snapshot(UserData(settings = imported)))
        for (mode in RestoreMode.entries) {
            val restored = Backup.prepare(source, empty, mode, localPrivacyAvailable = false)
            assertEquals(imported, restored.user.settings)
            assertEquals(imported, Codec.decodeUser(restored.snapshot.userJson).settings)
        }
    }

    @Test fun remapNeverDetachesALiveFutureVersionConfig() {
        val future = """{"v":99,"k":"FUTURE"}"""
        val user = UserData(widgetConfigsRaw = mapOf(7 to future))
        val result = remapBackupWidgets(user, intArrayOf(7), intArrayOf(7), mapOf(7 to WidgetKind.LIST))
        assertEquals(user, result)
        assertTrue(result.detachedWidgetIds.isEmpty())
    }

    @Test fun restoreSizeIsCappedAtEightMebibytes() {
        assertEquals(8 * 1024 * 1024, Backup.MAX_BYTES)
    }

    @Test fun exportStripsTheDeviceLocalBackupFolder() {
        val user = UserData(settings = Settings(
            autoBackup = AutoBackupFrequency.DAILY,
            autoBackupFolder = "content://tree/primary%3ABackups",
            autoBackupLastAt = 1_700_000_000_000L,
            autoBackupLastOk = true,
            autoBackupLastName = "stock-widget-backup-20261203.json",
        ))
        val exported = Backup.decode(Backup.encode(bundle().copy(snapshot = BackupSnapshot(Codec.encodeUser(user), empty.ledgerJson))))
        val settings = JSONObject(exported.snapshot.userJson).getJSONObject("settings")
        for (key in listOf("autoBackup", "autoBackupFolder", "autoBackupLastAt", "autoBackupLastOk", "autoBackupLastName")) {
            assertFalse(key in settings.keys().asSequence().toSet())
        }
    }

    @Test fun restoreKeepsThisDevicesAutoBackupConfig() {
        val imported = bundle().copy(snapshot = snapshot(UserData(settings = Settings(
            autoBackup = AutoBackupFrequency.WEEKLY,
            autoBackupFolder = "content://other-device/tree",
            autoBackupLastName = "stock-widget-backup-20260101.json",
        ))))
        val local = snapshot(UserData(settings = Settings(
            autoBackupFolder = "content://this-device/tree",
            autoBackupLastAt = 42L,
            autoBackupLastOk = true,
            autoBackupLastName = "stock-widget-backup-20261203.json",
        )))
        val result = Backup.prepare(imported, local, RestoreMode.REPLACE)
        assertEquals(AutoBackupFrequency.OFF, result.user.settings.autoBackup)
        assertEquals("content://this-device/tree", result.user.settings.autoBackupFolder)
        assertEquals(42L, result.user.settings.autoBackupLastAt)
        assertEquals("stock-widget-backup-20261203.json", result.user.settings.autoBackupLastName)
        // The written file must agree with the in-memory state, not resurrect the other folder.
        assertEquals("content://this-device/tree", Codec.decodeUser(result.snapshot.userJson).settings.autoBackupFolder)
    }

    @Test fun passphraseLengthCountsCodePointsFromACharArrayWithoutTrimming() {
        fun ok(text: String) = BackupEncryption.acceptablePassphrase(java.nio.CharBuffer.wrap(text.toCharArray()))
        val smile = "😀"
        assertTrue(ok("a".repeat(15)))
        assertFalse(ok("a".repeat(14)))
        assertFalse(ok("  " + "a".repeat(14) + "  "))
        assertTrue(ok(smile.repeat(15)))
        assertFalse(ok(smile.repeat(14)))
        assertTrue(ok("a".repeat(7) + " " + "b".repeat(7)))
    }

    @Test fun importRejectsPlanDatesOutsideYears1900To2200() {
        val plan = RecurringPlan(
            "p", "AAPL", Cadence.Monthly, LocalDate.of(2024, 1, 1), null, ZoneId.of("UTC"), LocalTime.NOON,
            BigDecimal.TEN, null, "USD", 2, HolidayPolicy.entries.first(),
        )
        val json = LedgerCodec.encode(Ledger(plans = listOf(plan)))
        fun attempt(text: String) {
            val source = bundle().copy(snapshot = BackupSnapshot(Codec.encodeUser(UserData()), text))
            Backup.prepare(source, empty, RestoreMode.REPLACE)
        }
        attempt(json)
        assertProblem(BackupProblem.INVALID) { attempt(json.replace("2024-01-01", "1899-12-31")) }
        assertProblem(BackupProblem.INVALID) { attempt(json.replace("2024-01-01", "2201-01-01")) }
    }

    @Test fun recoverSweepsOrphansAndKeepsThreeNewestSafetyCopies() {
        val dir = temp.newFolder()
        val files = BackupFiles(dir, syncDirectory = {})
        val state = snapshot(user("AAPL"))
        for (time in 1L..5L) files.restore(state, state, time * 1000)
        dir.resolve("restore-123.tmp").writeText("x")
        dir.resolve("restore-9-user.json.rollback").writeText("x")
        files.recover()
        val names = dir.list()!!.toSet()
        assertFalse("restore-123.tmp" in names)
        assertFalse("restore-9-user.json.rollback" in names)
        val copies = names.filter { ".pre-restore-" in it }
        assertEquals(setOf(3000L, 4000L, 5000L), copies.map { safetyCopyTime(it) }.toSet())
        assertEquals(6, copies.size)
        assertTrue("user.json" in names && "ledger.json" in names)
    }

    @Test fun legacyBackupRulesRequireClientSideEncryption() {
        val root = listOf(File("src/main/res/xml"), File("app/src/main/res/xml")).first { it.isDirectory }
        val rules = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(root.resolve("backup_rules.xml")).documentElement.getElementsByTagName("include")
        for (i in 0 until rules.length) {
            assertEquals("clientSideEncryption", (rules.item(i) as org.w3c.dom.Element).getAttribute("requireFlags"))
        }
    }

    private fun assertProblem(problem: BackupProblem, block: () -> Unit) {
        assertEquals(problem, assertThrows(BackupException::class.java) { block() }.problem)
    }

    private fun bundle() = BackupBundle(now, "1.0", empty)

    private fun snapshot(user: UserData = UserData(), transactions: List<Transaction> = emptyList()) =
        BackupSnapshot(Codec.encodeUser(user), LedgerCodec.encode(Ledger(transactions = transactions)))

    private fun user(symbol: String) = UserData(
        items = listOf(WatchItem(symbol, symbol)),
        watchlists = listOf(Watchlist("default", "Watchlist", listOf(symbol))),
    )

    private fun buy(id: String, symbol: String) = Transaction(
        id, symbol, TransactionType.BUY, 1L, quantity = BigDecimal.ONE, unitPrice = BigDecimal.TEN, currency = "USD",
    )
}
