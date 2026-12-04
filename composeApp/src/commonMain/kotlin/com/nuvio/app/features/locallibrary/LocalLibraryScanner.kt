package com.nuvio.app.features.locallibrary

/** Walks a user-granted folder and lists the video files inside (recursively). */
internal expect object LocalLibraryScanner {
    suspend fun scan(rootUri: String): List<LocalMediaFile>
}
