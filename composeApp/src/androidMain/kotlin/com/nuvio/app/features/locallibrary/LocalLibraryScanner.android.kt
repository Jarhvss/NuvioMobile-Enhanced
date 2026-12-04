package com.nuvio.app.features.locallibrary

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Storage Access Framework tree walk. Needs [initialize] from MainActivity. */
internal actual object LocalLibraryScanner {
    private var appContext: Context? = null
    private const val MaxDepth = 12

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    actual suspend fun scan(rootUri: String): List<LocalMediaFile> = withContext(Dispatchers.IO) {
        val context = appContext ?: return@withContext emptyList()
        val treeUri = Uri.parse(rootUri)
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return@withContext emptyList()
        val out = mutableListOf<LocalMediaFile>()
        walk(context, treeUri, rootDocId, emptyList(), 0, out)
        out
    }

    private fun walk(
        context: Context,
        treeUri: Uri,
        parentDocId: String,
        hints: List<String>,
        depth: Int,
        out: MutableList<LocalMediaFile>,
    ) {
        if (depth > MaxDepth) return
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val subdirs = mutableListOf<Pair<String, String>>()
        runCatching {
            context.contentResolver.query(children, projection, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    val mime = c.getString(2).orEmpty()
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        subdirs += id to name
                    } else if (mime.startsWith("video/") || LocalFilenameParser.isVideoFile(name)) {
                        out += LocalMediaFile(
                            uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id).toString(),
                            fileName = name,
                            sizeBytes = if (c.isNull(3)) 0L else c.getLong(3),
                            lastModifiedEpochMs = if (c.isNull(4)) 0L else c.getLong(4),
                            folderHints = hints,
                        )
                    }
                }
            }
        }
        subdirs.forEach { (id, name) -> walk(context, treeUri, id, hints + name, depth + 1, out) }
    }
}
