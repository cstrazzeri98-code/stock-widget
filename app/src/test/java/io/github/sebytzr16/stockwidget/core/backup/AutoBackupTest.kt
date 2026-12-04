package io.github.sebytzr16.stockwidget.core.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class AutoBackupTest {

    @Test
    fun fileNameUsesTheDayPattern() {
        assertEquals("stock-widget-backup-20261203.json", AutoBackup.fileName(LocalDate.of(2026, 12, 3)))
    }

    @Test
    fun dayOfReadsOnlyOurPattern() {
        assertEquals(LocalDate.of(2026, 12, 3), AutoBackup.dayOf("stock-widget-backup-20261203.json"))
        assertNull(AutoBackup.dayOf("stockwidget-backup-2026-12-03.json"))
        assertNull(AutoBackup.dayOf("notes.json"))
        assertNull(AutoBackup.dayOf("stock-widget-backup-20261340.json"))
    }

    @Test
    fun expiredKeepsNewestFiveAndIgnoresOtherFiles() {
        val names = listOf(
            "stock-widget-backup-20261101.json",
            "stock-widget-backup-20261102.json",
            "stock-widget-backup-20261103.json",
            "stock-widget-backup-20261104.json",
            "stock-widget-backup-20261105.json",
            "stock-widget-backup-20261106.json",
            "stock-widget-backup-20261107.json",
            "receipt.pdf",
            "my-own-backup.json",
        )
        assertEquals(
            listOf("stock-widget-backup-20261102.json", "stock-widget-backup-20261101.json"),
            AutoBackup.expired(names),
        )
    }

    @Test
    fun fiveOrFewerDeletesNothing() {
        val names = (1..5).map { AutoBackup.fileName(LocalDate.of(2026, 11, it)) }
        assertEquals(emptyList<String>(), AutoBackup.expired(names))
    }

    @Test
    fun expiredDocumentsRankByDocumentNotName() {
        // Two providers can hand back the same display name for different documents. The newest
        // five must be kept by document, so a stale duplicate cannot take a retained one with it.
        val names = (1..5).map { AutoBackup.fileName(LocalDate.of(2026, 11, it)) }
        val rows = names.mapIndexed { i, name -> "id$i" to name } +
            ("dup" to "stock-widget-backup-20261101.json")
        // Both 2026-11-01 rows are past the cutoff, but only one document may be deleted: the
        // name-based version would drop both and leave just four files.
        val expired = AutoBackup.expiredDocuments(rows)
        assertEquals(1, expired.size)
        assertEquals("stock-widget-backup-20261101.json", expired.single().second)
    }
}
