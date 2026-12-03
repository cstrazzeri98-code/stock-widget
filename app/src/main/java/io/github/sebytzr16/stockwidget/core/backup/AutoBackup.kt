package io.github.sebytzr16.stockwidget.core.backup

import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * File naming and retention for scheduled auto-backups. Only files the app itself named
 * `stock-widget-backup-YYYYMMDD.json` are ever considered, so pruning never touches anything
 * else the user keeps in the chosen folder.
 */
internal object AutoBackup {

    /** How many auto-backup files are kept; older ones of the same name pattern are deleted. */
    const val KEEP = 5

    private val NAME = Regex("""^stock-widget-backup-(\d{8})\.json$""")
    private val DAY = DateTimeFormatter.BASIC_ISO_DATE

    /** The file name for a backup taken on [date], e.g. `stock-widget-backup-20261203.json`. */
    fun fileName(date: LocalDate): String = "stock-widget-backup-${date.format(DAY)}.json"

    /** The day encoded in an auto-backup file name, or null when the name is not ours. */
    fun dayOf(name: String): LocalDate? {
        val value = NAME.matchEntire(name)?.groupValues?.get(1) ?: return null
        return try {
            LocalDate.parse(value, DAY)
        } catch (_: java.time.format.DateTimeParseException) {
            null
        }
    }

    /**
     * The auto-backup file names to delete so at most [KEEP] remain, keeping the newest by day.
     * Names that are not auto-backup files are ignored entirely.
     */
    fun expired(names: Collection<String>): List<String> =
        names.mapNotNull { name -> dayOf(name)?.let { it to name } }
            .sortedByDescending { it.first }
            .drop(KEEP)
            .map { it.second }

    /**
     * The (document id, name) rows to delete so at most [KEEP] auto-backups remain. Ranking is
     * per document rather than per name, so a provider that allows duplicate display names cannot
     * let an expired duplicate take a retained backup with it. Non-matching rows are ignored.
     */
    fun expiredDocuments(rows: List<Pair<String, String>>): List<Pair<String, String>> =
        rows.mapNotNull { (id, name) -> dayOf(name)?.let { it to (id to name) } }
            .sortedByDescending { it.first }
            .drop(KEEP)
            .map { it.second }
}
