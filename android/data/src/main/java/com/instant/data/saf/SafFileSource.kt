package com.instant.data.saf

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.instant.core.model.FileEntry
import java.io.InputStream
import java.security.MessageDigest
import javax.inject.Inject

/**
 * PRD §4/§9: "Prefer picker grants; do not request broad all-files access." All file access in
 * Instant goes through SAF document URIs returned by ACTION_OPEN_DOCUMENT /
 * ACTION_OPEN_DOCUMENT_TREE — never MANAGE_EXTERNAL_STORAGE or a filesystem path scan.
 */
class SafFileSource @Inject constructor(private val context: Context) {

    /** Single-file picks: builds one FileEntry per selected document, hashing as it streams. */
    fun buildFileEntries(uris: List<Uri>): List<FileEntry> = uris.map { uri -> toFileEntry(uri, relativePath = displayNameOf(uri)) }

    /**
     * Folder picks (ACTION_OPEN_DOCUMENT_TREE): walks the document tree preserving relative
     * paths, "subject to Android provider support" per PRD §4 — some providers don't expose a
     * walkable tree, in which case the caller should fall back to a flat single-level listing.
     */
    fun buildFolderEntries(treeUri: Uri): List<FileEntry> {
        val entries = mutableListOf<FileEntry>()
        walk(treeUri, DocumentsContract.getTreeDocumentId(treeUri), relativePrefix = "", entries)
        return entries
    }

    private fun walk(treeUri: Uri, documentId: String, relativePrefix: String, out: MutableList<FileEntry>) {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)
        context.contentResolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            ),
            null, null, null
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val childId = cursor.getString(idCol)
                val name = cursor.getString(nameCol)
                val mime = cursor.getString(mimeCol)
                // Guard against path traversal from a malicious/buggy provider (PRD open decision:
                // "Folder and filesystem policy — path safety"): reject any segment escaping the tree.
                require(!name.contains("..") && !name.contains('/')) { "unsafe document name: $name" }
                val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                val relativePath = if (relativePrefix.isEmpty()) name else "$relativePrefix/$name"
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    walk(treeUri, childId, relativePath, out)
                } else {
                    out += toFileEntry(childUri, relativePath)
                }
            }
        }
    }

    private fun toFileEntry(uri: Uri, relativePath: String): FileEntry {
        val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
        var size = 0L
        val digest = MessageDigest.getInstance("SHA-256")
        context.contentResolver.openInputStream(uri)?.use { input: InputStream ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
                size += read
            }
        }
        val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
        return FileEntry(relativePath = relativePath, sizeBytes = size, mimeType = mime, sha256 = sha256)
    }

    private fun displayNameOf(uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                val col = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                if (cursor.moveToFirst()) return cursor.getString(col)
            }
        return uri.lastPathSegment ?: "unknown"
    }
}
