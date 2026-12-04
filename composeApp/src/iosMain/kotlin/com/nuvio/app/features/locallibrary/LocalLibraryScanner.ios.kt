package com.nuvio.app.features.locallibrary

/**
 * TODO(ios): walk the security-scoped folder bookmark with NSFileManager (see
 * features/downloads/DownloadLocationBookmark.ios.kt for the bookmark handling) and return the
 * video files. Until then iOS finds nothing, so the library stays empty there.
 */
internal actual object LocalLibraryScanner {
    actual suspend fun scan(rootUri: String): List<LocalMediaFile> = emptyList()
}
