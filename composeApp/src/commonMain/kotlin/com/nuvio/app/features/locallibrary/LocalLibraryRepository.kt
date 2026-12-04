package com.nuvio.app.features.locallibrary

import com.nuvio.app.core.storage.AppFileCache
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.downloads.DownloadsClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val SnapshotPath = "local_library/snapshot.json"
private const val MaxCachedCast = 60
private const val MaxCachedEpisodes = 3_000

private val localLibraryJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

data class LocalLibraryUiState(
    val roots: List<LocalLibraryRoot> = emptyList(),
    val entries: List<LocalLibraryEntry> = emptyList(),
    val metaById: Map<String, LocalCachedMeta> = emptyMap(),
    val artworkAddonManifestUrl: String? = null,
    val isScanning: Boolean = false,
    val isMatching: Boolean = false,
    val matchedCount: Int = 0,
    val totalToMatch: Int = 0,
) {
    val unmatched: List<LocalLibraryEntry>
        get() = entries.filter { it.state == LocalMatchState.Unmatched }

    /** Matched entries grouped per title, ready for a grid of posters. */
    val titles: List<LocalLibraryTitle>
        get() = entries
            .filter { it.match != null }
            .groupBy { it.match!!.metaId }
            .mapNotNull { (id, files) ->
                val meta = metaById[id] ?: return@mapNotNull null
                LocalLibraryTitle(meta = meta, files = files)
            }
            .sortedBy { it.meta.name.lowercase() }
}

data class LocalLibraryTitle(
    val meta: LocalCachedMeta,
    val files: List<LocalLibraryEntry>,
)

/**
 * Local media library: scanned files are parsed, matched to addon items, and the addon metadata
 * (posters with badges, title logo, backdrop, cast, episodes) is frozen into a snapshot on disk.
 *
 * Kept separate from Downloads on purpose: Downloads can auto-delete watched files, and these
 * are the user's own files.
 */
object LocalLibraryRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(LocalLibraryUiState())
    val uiState: StateFlow<LocalLibraryUiState> = _uiState.asStateFlow()

    private var loaded = false
    private var job: Job? = null

    fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val payload = AppFileCache.read(SnapshotPath)?.takeIf { it.isNotBlank() } ?: return
        val snapshot = runCatching { localLibraryJson.decodeFromString<LocalLibrarySnapshot>(payload) }
            .getOrNull() ?: return
        _uiState.value = _uiState.value.copy(
            roots = snapshot.roots,
            entries = snapshot.entries,
            metaById = snapshot.metaById,
            artworkAddonManifestUrl = snapshot.artworkAddonManifestUrl,
        )
    }

    // ---- roots -------------------------------------------------------------------------------

    fun addRoot(uri: String, label: String) {
        ensureLoaded()
        if (_uiState.value.roots.any { it.uri == uri }) return
        update { it.copy(roots = it.roots + LocalLibraryRoot(uri, label)) }
    }

    fun removeRoot(uri: String) {
        ensureLoaded()
        update { it.copy(roots = it.roots.filterNot { r -> r.uri == uri }) }
    }

    fun setArtworkAddon(manifestUrl: String?) {
        ensureLoaded()
        update { it.copy(artworkAddonManifestUrl = manifestUrl) }
    }

    // ---- scan --------------------------------------------------------------------------------

    /** Scans every root, merges the result, then matches whatever is new. */
    fun scanAll() {
        ensureLoaded()
        job?.cancel()
        job = scope.launch {
            _uiState.value = _uiState.value.copy(isScanning = true)
            try {
                val found = mutableListOf<LocalMediaFile>()
                var allRootsOk = true
                for (root in _uiState.value.roots) {
                    val result = runCatching { LocalLibraryScanner.scan(root.uri) }
                    result.onSuccess { found += it }
                    result.onFailure { if (it is CancellationException) throw it; allRootsOk = false }
                }
                mergeScan(found, pruneMissing = allRootsOk)
            } finally {
                _uiState.value = _uiState.value.copy(isScanning = false)
            }
            matchPendingInternal()
        }
    }

    internal fun mergeScan(files: List<LocalMediaFile>, pruneMissing: Boolean) {
        val now = DownloadsClock.nowEpochMs()
        val existing = _uiState.value.entries.associateBy { it.key }
        val merged = files.map { file ->
            val old = existing[file.uri]
            if (old != null && old.file.fileName == file.fileName) {
                old.copy(file = file)
            } else {
                LocalLibraryEntry(
                    file = file,
                    parsed = LocalFilenameParser.parse(file.fileName, file.folderHints),
                    updatedAtEpochMs = now,
                )
            }
        }
        val kept = if (pruneMissing) {
            merged
        } else {
            val seen = merged.map { it.key }.toSet()
            merged + existing.values.filter { it.key !in seen }
        }
        update { state ->
            val usedIds = kept.mapNotNull { it.match?.metaId }.toSet()
            state.copy(
                entries = kept.sortedBy { it.file.fileName.lowercase() },
                metaById = state.metaById.filterKeys { it in usedIds },
            )
        }
    }

    // ---- matching ----------------------------------------------------------------------------

    fun matchPending() {
        ensureLoaded()
        job?.cancel()
        job = scope.launch { matchPendingInternal() }
    }

    private suspend fun matchPendingInternal() {
        val todo = _uiState.value.entries.filter {
            it.state == LocalMatchState.Pending || it.state == LocalMatchState.Unmatched
        }
        if (todo.isEmpty()) return
        _uiState.value = _uiState.value.copy(isMatching = true, matchedCount = 0, totalToMatch = todo.size)
        try {
            val addons = AddonRepository.uiState.value.addons
            // One lookup per distinct title: a season of episodes shares a single search.
            val byTitle = todo.groupBy { Triple(it.parsed.title.lowercase(), it.parsed.year, it.parsed.isEpisode) }
            var done = 0
            for ((_, group) in byTitle) {
                val parsed = group.first().parsed
                val best = LocalLibraryMatcher.search(parsed, addons).firstOrNull()
                if (best != null && best.score >= LocalLibraryMatcher.AutoAcceptScore) {
                    val meta = ensureMeta(best.preview.type, best.preview.id, best.addonManifestUrl, best)
                    group.forEach { entry ->
                        setEntry(
                            entry.key,
                            if (meta != null) {
                                entry.copy(
                                    state = LocalMatchState.Matched,
                                    match = LocalMatch(best.preview.id, best.preview.type, best.score),
                                )
                            } else {
                                entry.copy(state = LocalMatchState.Unmatched)
                            },
                        )
                    }
                } else {
                    group.forEach { setEntry(it.key, it.copy(state = LocalMatchState.Unmatched)) }
                }
                done += group.size
                _uiState.value = _uiState.value.copy(matchedCount = done)
            }
        } finally {
            _uiState.value = _uiState.value.copy(isMatching = false)
        }
    }

    /** Candidates for the "fix match" sheet. */
    suspend fun candidatesFor(entryKey: String, query: String? = null): List<LocalMatchCandidate> {
        ensureLoaded()
        val entry = _uiState.value.entries.firstOrNull { it.key == entryKey } ?: return emptyList()
        return LocalLibraryMatcher.search(entry.parsed, AddonRepository.uiState.value.addons, query)
    }

    /**
     * User picked a match by hand. Applies to every file that currently shares the same parsed
     * title so a whole season is fixed at once. Manual matches survive rescans.
     */
    fun setManualMatch(entryKey: String, candidate: LocalMatchCandidate) {
        ensureLoaded()
        scope.launch {
            val entry = _uiState.value.entries.firstOrNull { it.key == entryKey } ?: return@launch
            val meta = ensureMeta(candidate.preview.type, candidate.preview.id, candidate.addonManifestUrl, candidate)
                ?: return@launch
            val siblings = _uiState.value.entries.filter {
                it.key == entryKey || (
                    it.parsed.title.equals(entry.parsed.title, ignoreCase = true) &&
                        it.parsed.isEpisode == entry.parsed.isEpisode &&
                        it.state != LocalMatchState.Manual
                    )
            }
            siblings.forEach {
                setEntry(
                    it.key,
                    it.copy(
                        state = LocalMatchState.Manual,
                        match = LocalMatch(meta.metaId, meta.metaType, 1.0),
                    ),
                )
            }
        }
    }

    /** Re-fetches metadata and artwork for one title (poster/badge changes, new episodes). */
    fun refreshMeta(metaId: String) {
        ensureLoaded()
        scope.launch {
            val old = _uiState.value.metaById[metaId] ?: return@launch
            fetchAndStoreMeta(old.metaType, old.metaId, preferredAddonUrl = null, hit = null, force = true)
        }
    }

    // ---- metadata cache ----------------------------------------------------------------------

    private suspend fun ensureMeta(
        type: String,
        id: String,
        addonManifestUrl: String?,
        hit: LocalMatchCandidate?,
    ): LocalCachedMeta? {
        _uiState.value.metaById[id]?.let { return it }
        return fetchAndStoreMeta(type, id, addonManifestUrl, hit, force = false)
    }

    private suspend fun fetchAndStoreMeta(
        type: String,
        id: String,
        preferredAddonUrl: String?,
        hit: LocalMatchCandidate?,
        force: Boolean,
    ): LocalCachedMeta? {
        val details = runCatching {
            MetaDetailsRepository.fetch(type = type, id = id, cacheResult = false, useCache = !force)
        }.onFailure { if (it is CancellationException) throw it }.getOrNull()

        val artworkUrl = _uiState.value.artworkAddonManifestUrl
        val hitPoster = hit?.preview?.let { it.poster ?: it.rawPosterUrl }
        // Poster from the user's badge addon wins; otherwise meta poster; otherwise the search hit.
        val poster = when {
            artworkUrl != null && hit?.addonManifestUrl == artworkUrl && hitPoster != null -> hitPoster
            else -> details?.poster ?: hitPoster
        }
        val meta = when {
            details != null -> details.toCached(poster, preferredAddonUrl ?: hit?.addonManifestUrl)
            hit != null -> LocalCachedMeta(
                metaId = id,
                metaType = type,
                name = hit.preview.name,
                poster = poster,
                background = hit.preview.banner,
                logo = hit.preview.logo,
                description = hit.preview.description,
                releaseInfo = hit.preview.releaseInfo,
                imdbRating = hit.preview.imdbRating,
                genres = hit.preview.genres,
                sourceAddon = hit.addonManifestUrl,
                fetchedAtEpochMs = DownloadsClock.nowEpochMs(),
            )
            else -> return null
        }
        update { it.copy(metaById = it.metaById + (id to meta)) }
        return meta
    }

    private fun MetaDetails.toCached(poster: String?, sourceAddon: String?): LocalCachedMeta =
        LocalCachedMeta(
            metaId = id,
            metaType = type,
            name = name,
            poster = poster,
            background = background,
            logo = logo,
            description = description,
            releaseInfo = releaseInfo,
            runtime = runtime,
            imdbRating = imdbRating,
            ageRating = ageRating,
            genres = genres,
            director = director,
            writer = writer,
            cast = cast.take(MaxCachedCast).map { LocalCachedCast(it.name, it.role, it.photo, it.tmdbId) },
            seasonPosters = seasonPosters,
            episodes = videos.take(MaxCachedEpisodes).map {
                LocalCachedEpisode(
                    id = it.id,
                    title = it.title,
                    season = it.season,
                    episode = it.episode,
                    released = it.released,
                    thumbnail = it.thumbnail,
                    overview = it.overview,
                    runtime = it.runtime,
                )
            },
            sourceAddon = sourceAddon,
            fetchedAtEpochMs = DownloadsClock.nowEpochMs(),
        )

    // ---- lookups for the player / details page -----------------------------------------------

    /** Local file for a movie, or for an episode when [season] and [episode] are given. */
    fun findPlayable(metaId: String, season: Int? = null, episode: Int? = null): LocalLibraryEntry? {
        ensureLoaded()
        return _uiState.value.entries.firstOrNull { e ->
            e.match?.metaId == metaId &&
                if (season != null && episode != null) {
                    e.parsed.season == season &&
                        (e.parsed.episode == episode || episode in e.parsed.extraEpisodes)
                } else {
                    !e.parsed.isEpisode
                }
        }
    }

    /** The episode id (e.g. "tt123:1:2") the addon uses, needed for watch progress. */
    fun videoIdFor(entry: LocalLibraryEntry): String? {
        val match = entry.match ?: return null
        if (!entry.parsed.isEpisode) return match.metaId
        val meta = _uiState.value.metaById[match.metaId] ?: return null
        return meta.episodes.firstOrNull {
            it.season == entry.parsed.season && it.episode == entry.parsed.episode
        }?.id
    }

    // ---- internals ---------------------------------------------------------------------------

    private fun setEntry(key: String, entry: LocalLibraryEntry) {
        update { state ->
            state.copy(
                entries = state.entries.map { if (it.key == key) entry.copy(updatedAtEpochMs = DownloadsClock.nowEpochMs()) else it },
            )
        }
    }

    private fun update(transform: (LocalLibraryUiState) -> LocalLibraryUiState) {
        _uiState.update(transform)
        persist()
    }

    private fun persist() {
        val s = _uiState.value
        val payload = runCatching {
            localLibraryJson.encodeToString(
                LocalLibrarySnapshot(
                    roots = s.roots,
                    entries = s.entries,
                    metaById = s.metaById,
                    artworkAddonManifestUrl = s.artworkAddonManifestUrl,
                ),
            )
        }.getOrNull() ?: return
        AppFileCache.write(SnapshotPath, payload)
    }
}
