package com.nuvio.app.features.locallibrary

import kotlinx.serialization.Serializable

/** A video file found by a platform scanner. [uri] is whatever the player can open (content:// or file://). */
@Serializable
data class LocalMediaFile(
    val uri: String,
    val fileName: String,
    val sizeBytes: Long = 0L,
    val lastModifiedEpochMs: Long = 0L,
    /** Folder names from the scanned root down to the file, used as extra matching hints. */
    val folderHints: List<String> = emptyList(),
)

/** What the filename parser extracted. */
@Serializable
data class ParsedLocalName(
    val title: String,
    val year: Int? = null,
    val season: Int? = null,
    val episode: Int? = null,
    /** Extra episode numbers for multi-episode files, e.g. S01E01E02 or S01E01-E03. */
    val extraEpisodes: List<Int> = emptyList(),
    val isEpisode: Boolean = season != null && episode != null,
)

@Serializable
enum class LocalMatchState {
    /** Not looked up yet. */
    Pending,
    /** Matched automatically with good confidence. */
    Matched,
    /** User picked the match by hand; never overwritten by a rescan. */
    Manual,
    /** Lookup ran but nothing good enough was found. */
    Unmatched,
}

/** The addon item a file was matched to, plus the confidence of the match. */
@Serializable
data class LocalMatch(
    /** Addon/meta id, e.g. tt0137523. Used for /meta and for Continue Watching. */
    val metaId: String,
    /** "movie" or "series". */
    val metaType: String,
    val score: Double = 0.0,
)

@Serializable
data class LocalLibraryEntry(
    val file: LocalMediaFile,
    val parsed: ParsedLocalName,
    val state: LocalMatchState = LocalMatchState.Pending,
    val match: LocalMatch? = null,
    val updatedAtEpochMs: Long = 0L,
) {
    val key: String get() = file.uri
}

/** Frozen copy of everything the details page needs, so the library works offline. */
@Serializable
data class LocalCachedCast(
    val name: String,
    val role: String? = null,
    val photo: String? = null,
    val tmdbId: Int? = null,
)

@Serializable
data class LocalCachedEpisode(
    val id: String,
    val title: String,
    val season: Int? = null,
    val episode: Int? = null,
    val released: String? = null,
    val thumbnail: String? = null,
    val overview: String? = null,
    val runtime: Int? = null,
)

/**
 * Metadata snapshot for one matched title. Image fields hold the final URLs exactly as the
 * addon returned them, so badge-overlay posters (e.g. from a "fr badges" addon) stay intact.
 */
@Serializable
data class LocalCachedMeta(
    val metaId: String,
    val metaType: String,
    val name: String,
    val poster: String? = null,
    val background: String? = null,
    /** Title logo (the "title png"). */
    val logo: String? = null,
    val description: String? = null,
    val releaseInfo: String? = null,
    val runtime: String? = null,
    val imdbRating: String? = null,
    val ageRating: String? = null,
    val genres: List<String> = emptyList(),
    val director: List<String> = emptyList(),
    val writer: List<String> = emptyList(),
    val cast: List<LocalCachedCast> = emptyList(),
    val seasonPosters: Map<Int, String> = emptyMap(),
    val episodes: List<LocalCachedEpisode> = emptyList(),
    /** Id of the addon that supplied this meta, so a refresh can prefer the same one. */
    val sourceAddon: String? = null,
    val fetchedAtEpochMs: Long = 0L,
)

@Serializable
data class LocalLibraryRoot(
    /** Persisted tree URI from the folder picker. */
    val uri: String,
    val label: String,
)

@Serializable
data class LocalLibrarySnapshot(
    val roots: List<LocalLibraryRoot> = emptyList(),
    val entries: List<LocalLibraryEntry> = emptyList(),
    val metaById: Map<String, LocalCachedMeta> = emptyMap(),
    /**
     * Manifest URL of the addon whose posters should win when matching (e.g. a "fr badges" poster
     * addon). Null means: use the poster from the meta response, falling back to the search hit.
     */
    val artworkAddonManifestUrl: String? = null,
)
