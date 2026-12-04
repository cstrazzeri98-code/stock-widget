package io.github.sebytzr16.stockwidget.work

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import io.github.sebytzr16.stockwidget.BuildConfig
import io.github.sebytzr16.stockwidget.core.backup.AutoBackup
import io.github.sebytzr16.stockwidget.core.backup.Backup
import io.github.sebytzr16.stockwidget.core.backup.BackupBundle
import io.github.sebytzr16.stockwidget.repository
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Writes the same JSON a manual "Export backup" produces into the folder the user picked with
 * the Storage Access Framework, then keeps only the newest [AutoBackup.KEEP] auto-backups.
 * Auto-backups are never encrypted; the setting says so.
 */
internal object AutoBackupRunner {

    /** The worker and "Back up now" share the folder, so their writes and prunes must not interleave. */
    private val lock = Mutex()

    private const val STAGING = ".staging"
    private const val REPLACED = ".replaced"

    /** Only temporary files this app named: never delete an unrelated `.staging`/`.replaced` file. */
    private val TEMP = Regex("""stock-widget-backup-\d{8}\.json(\.staging|\.replaced)""")

    /** One child of the picked folder; [directory] rows are never overwritten or pruned. */
    private data class Child(val id: String, val name: String, val directory: Boolean)

    /**
     * Writes one backup to [treeUri] and prunes old ones. Returns the file name written.
     * [stillAllowed] is checked before the new file is committed and again before pruning, so a
     * scheduled run that is cancelled or whose folder changed mid-write leaves the folder alone.
     */
    suspend fun run(
        context: Context,
        treeUri: Uri,
        now: Long = System.currentTimeMillis(),
        stillAllowed: () -> Boolean = { true },
    ): String {
        val repo = context.repository
        val snapshot = repo.backupSnapshot()
        val bytes = Backup.encode(BackupBundle(Instant.now(), BuildConfig.VERSION_NAME, snapshot))
        val resolver = context.contentResolver
        val name = AutoBackup.fileName(Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate())
        try {
            lock.withLock {
                writeFile(resolver, treeUri, name, bytes, stillAllowed)
                // A run cancelled while the file was written must not prune a folder it left.
                coroutineContext.ensureActive()
                if (stillAllowed()) prune(resolver, treeUri)
            }
        } finally {
            bytes.fill(0)
        }
        return name
    }

    private fun childrenUri(treeUri: Uri): Uri =
        DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))

    private fun documentUri(treeUri: Uri, documentId: String): Uri =
        DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)

    /**
     * Stages the new file under a temporary name, then swaps it in. The previous same-day backup
     * is only removed once the replacement is complete, so a failed write can never truncate it.
     */
    private fun writeFile(
        resolver: ContentResolver,
        treeUri: Uri,
        name: String,
        bytes: ByteArray,
        stillAllowed: () -> Boolean,
    ) {
        val stagingName = name + STAGING
        val existing = children(resolver, treeUri)
        // Staging and replacement files left by an interrupted run are ours to clear.
        for (child in existing) {
            if (!child.directory && TEMP.matches(child.name)) {
                deleteDocument(resolver, documentUri(treeUri, child.id))
            }
        }
        val staging = createDocument(resolver, treeUri, stagingName)
        // Write and close the staged copy first: the bytes are proven writable before the old file
        // is touched, so a failure here leaves the previous backup intact.
        try {
            resolver.openOutputStream(staging, "wt")?.use { it.write(bytes) }
                ?: throw IOException("Cannot open $stagingName for writing")
        } catch (failure: IOException) {
            runCatching { deleteDocument(resolver, staging) }
            throw failure
        }
        if (!stillAllowed()) {
            deleteDocument(resolver, staging)
            throw IOException("Backup destination changed")
        }
        if (swap(resolver, treeUri, staging, name, existing)) {
            // The rename already moved the staging document onto the target name; deleting it here
            // would remove the backup we just wrote on providers that keep the document id.
            return
        }
        // renameDocument is optional for a DocumentsProvider. Without it, fall back to overwriting
        // the same-day file with the bytes already staged: still no partial write, only no swap.
        val current = existing.firstOrNull { it.name == name && !it.directory }
        val target = current?.let { documentUri(treeUri, it.id) } ?: createDocument(resolver, treeUri, name)
        try {
            resolver.openOutputStream(target, "wt")?.use { it.write(bytes) }
                ?: throw IOException("Cannot open $name for writing")
        } finally {
            deleteDocument(resolver, staging)
        }
    }

    /** Moves [staging] onto [name], keeping the same-day predecessor until the swap succeeds. */
    private fun swap(
        resolver: ContentResolver,
        treeUri: Uri,
        staging: Uri,
        name: String,
        existing: List<Child>,
    ): Boolean {
        val current = existing.firstOrNull { it.name == name && !it.directory }
        if (current != null) {
            val replaced = rename(resolver, documentUri(treeUri, current.id), name + REPLACED) ?: return false
            if (!commit(resolver, staging, name)) {
                // The staged file could not take the name; put the old one back and let the
                // caller fall through to the verified direct write.
                rename(resolver, replaced, name)
                return false
            }
            deleteDocument(resolver, replaced)
            return true
        }
        return commit(resolver, staging, name)
    }

    private fun createDocument(resolver: ContentResolver, treeUri: Uri, name: String): Uri =
        DocumentsContract.createDocument(resolver, childrenUri(treeUri), "application/json", name)
            ?: throw IOException("Cannot create $name")

    private fun rename(resolver: ContentResolver, document: Uri, name: String): Uri? =
        runCatching { DocumentsContract.renameDocument(resolver, document, name) }.getOrNull()

    private fun commit(resolver: ContentResolver, staging: Uri, name: String): Boolean =
        runCatching { DocumentsContract.renameDocument(resolver, staging, name) }.getOrNull() != null

    private fun prune(resolver: ContentResolver, treeUri: Uri) {
        val files = children(resolver, treeUri).filter { !it.directory }.map { it.id to it.name }
        val expired = AutoBackup.expiredDocuments(files)
        // Best effort: the new backup is already written, so a single undeletable old file must
        // not turn a successful run into a reported failure.
        for ((id, _) in expired) {
            deleteDocument(resolver, documentUri(treeUri, id))
        }
    }

    /** Deletes one document; false when the provider reported that it could not. */
    private fun deleteDocument(resolver: ContentResolver, document: Uri): Boolean =
        runCatching { DocumentsContract.deleteDocument(resolver, document) }.getOrDefault(false)

    /** Files and directories in the picked folder, so retention can skip directories. */
    private fun children(resolver: ContentResolver, treeUri: Uri): List<Child> {
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        val result = ArrayList<Child>()
        resolver.query(childrenUri(treeUri), projection, null, null, null)?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val id = cursor.getString(idColumn) ?: continue
                val name = cursor.getString(nameColumn) ?: continue
                val directory = cursor.getString(mimeColumn) == DocumentsContract.Document.MIME_TYPE_DIR
                result += Child(id, name, directory)
            }
        } ?: throw IOException("Cannot list the backup folder")
        return result
    }
}
