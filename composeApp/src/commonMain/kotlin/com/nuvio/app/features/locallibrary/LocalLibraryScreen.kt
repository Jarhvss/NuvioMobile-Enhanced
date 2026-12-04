package com.nuvio.app.features.locallibrary

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.settings.DownloadLocationPicker
import kotlinx.coroutines.launch

/**
 * Local library screen: posters (badges kept as returned by the addon), per-title detail with
 * title logo, backdrop, cast and files, plus an unmatched list with "fix match".
 */
@Composable
fun LocalLibraryScreen(
    onBack: () -> Unit,
    onPlay: (LocalLibraryEntry, LocalCachedMeta?) -> Unit,
) {
    LaunchedEffect(Unit) { LocalLibraryRepository.ensureLoaded() }
    val state by LocalLibraryRepository.uiState.collectAsStateWithLifecycle()
    val addons by AddonRepository.uiState.collectAsStateWithLifecycle()

    var showPicker by remember { mutableStateOf(false) }
    var openTitle by remember { mutableStateOf<String?>(null) }
    var fixing by remember { mutableStateOf<LocalLibraryEntry?>(null) }
    var showSettings by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
            Text("Local library", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = { showPicker = true }) { Icon(Icons.Rounded.CreateNewFolder, contentDescription = "Add folder") }
            IconButton(onClick = { LocalLibraryRepository.scanAll() }, enabled = state.roots.isNotEmpty()) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Scan")
            }
            TextButton(onClick = { showSettings = true }) { Text("Artwork") }
        }

        if (state.isScanning || state.isMatching) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    if (state.isScanning) "Scanning folders…" else "Matching ${state.matchedCount}/${state.totalToMatch}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        if (state.roots.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Add a folder to build your library.", style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            val titles = state.titles
            LazyVerticalGrid(
                columns = GridCells.Adaptive(110.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(titles, key = { it.meta.metaId }) { title ->
                    Column(Modifier.clickable { openTitle = title.meta.metaId }) {
                        AsyncImage(
                            model = title.meta.poster,
                            contentDescription = title.meta.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(10.dp)),
                        )
                        Text(
                            title.meta.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
                val unmatched = state.unmatched
                if (unmatched.isNotEmpty()) {
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        Text("Unmatched (${unmatched.size})", style = MaterialTheme.typography.titleMedium)
                    }
                    items(unmatched, key = { "u:" + it.key }, span = {
                        androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan)
                    }) { entry ->
                        Row(
                            Modifier.fillMaxWidth().clickable { fixing = entry }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(entry.file.fileName, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            TextButton(onClick = { fixing = entry }) { Text("Fix match") }
                        }
                    }
                }
            }
        }
    }

    if (showPicker) {
        DownloadLocationPicker(
            onLocationSelected = { uri ->
                LocalLibraryRepository.addRoot(uri, uri.substringAfterLast("%3A").substringAfterLast(':').ifBlank { uri })
                LocalLibraryRepository.scanAll()
            },
            onDismiss = { showPicker = false },
        )
    }

    openTitle?.let { id ->
        val title = state.titles.firstOrNull { it.meta.metaId == id }
        if (title == null) openTitle = null else TitleDialog(
            title = title,
            onDismiss = { openTitle = null },
            onPlay = { entry -> openTitle = null; onPlay(entry, title.meta) },
            onFix = { entry -> openTitle = null; fixing = entry },
            onRefresh = { LocalLibraryRepository.refreshMeta(id) },
        )
    }

    fixing?.let { entry ->
        FixMatchDialog(entry = entry, onDismiss = { fixing = null })
    }

    if (showSettings) {
        AlertDialog(
            onDismissRequest = { showSettings = false },
            confirmButton = { TextButton(onClick = { showSettings = false }) { Text("Done") } },
            title = { Text("Poster source") },
            text = {
                Column {
                    Text(
                        "Pick the addon whose posters to use (e.g. your badges addon). Posters are saved as the addon returns them, badges included.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(8.dp))
                    PosterSourceRow("Meta poster (default)", state.artworkAddonManifestUrl == null) {
                        LocalLibraryRepository.setArtworkAddon(null)
                    }
                    addons.addons.filter { it.manifest != null }.forEach { addon ->
                        PosterSourceRow(addon.displayTitle, state.artworkAddonManifestUrl == addon.manifestUrl) {
                            LocalLibraryRepository.setArtworkAddon(addon.manifestUrl)
                        }
                    }
                    Text(
                        "Changing this applies to titles matched or refreshed afterwards.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            },
        )
    }
}

@Composable
private fun PosterSourceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (selected) "●  $label" else "○  $label")
    }
}

@Composable
private fun TitleDialog(
    title: LocalLibraryTitle,
    onDismiss: () -> Unit,
    onPlay: (LocalLibraryEntry) -> Unit,
    onFix: (LocalLibraryEntry) -> Unit,
    onRefresh: () -> Unit,
) {
    val meta = title.meta
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = { TextButton(onClick = onRefresh) { Text("Refresh metadata") } },
        title = {
            if (meta.logo != null) {
                AsyncImage(
                    model = meta.logo,
                    contentDescription = meta.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                )
            } else {
                Text(meta.name)
            }
        },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Text(
                        listOfNotNull(meta.releaseInfo, meta.runtime, meta.imdbRating?.let { "★ $it" }, meta.ageRating)
                            .joinToString("  ·  "),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                if (meta.genres.isNotEmpty()) item { Text(meta.genres.joinToString(", "), style = MaterialTheme.typography.bodySmall) }
                meta.description?.let { item { Text(it, style = MaterialTheme.typography.bodyMedium) } }
                if (meta.cast.isNotEmpty()) {
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(meta.cast) { person ->
                                Column(Modifier.width(64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    AsyncImage(
                                        model = person.photo,
                                        contentDescription = person.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(56.dp).clip(RoundedCornerShape(28.dp)),
                                    )
                                    Text(person.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
                item { HorizontalDivider() }
                items(title.files.sortedWith(compareBy({ it.parsed.season ?: 0 }, { it.parsed.episode ?: 0 }, { it.file.fileName })), key = { it.key }) { entry ->
                    Row(Modifier.fillMaxWidth().clickable { onPlay(entry) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(entryLabel(entry, meta), modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { onFix(entry) }) { Text("Wrong?") }
                    }
                }
            }
        },
    )
}

private fun entryLabel(entry: LocalLibraryEntry, meta: LocalCachedMeta): String {
    if (!entry.parsed.isEpisode) return entry.file.fileName
    val ep = meta.episodes.firstOrNull { it.season == entry.parsed.season && it.episode == entry.parsed.episode }
    val code = "S${entry.parsed.season.toString().padStart(2, '0')}E${entry.parsed.episode.toString().padStart(2, '0')}"
    return if (ep != null) "$code  ${ep.title}" else "$code  ${entry.file.fileName}"
}

@Composable
private fun FixMatchDialog(entry: LocalLibraryEntry, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf(entry.parsed.title) }
    var results by remember { mutableStateOf<List<LocalMatchCandidate>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }

    fun runSearch() {
        scope.launch {
            loading = true
            results = runCatching { LocalLibraryRepository.candidatesFor(entry.key, query) }.getOrDefault(emptyList())
            loading = false
        }
    }
    LaunchedEffect(Unit) { runSearch() }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("Fix match") },
        text = {
            Column {
                Text(entry.file.fileName, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = { runSearch() }) { Text("Search") }
                if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                LazyColumn(Modifier.height(280.dp)) {
                    items(results.take(20), key = { it.preview.id + it.addonManifestUrl }) { c ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                LocalLibraryRepository.setManualMatch(entry.key, c)
                                onDismiss()
                            }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AsyncImage(
                                model = c.preview.poster,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.width(40.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(4.dp)),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(c.preview.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    listOfNotNull(c.preview.releaseInfo, c.preview.type).joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                }
            }
        },
    )
}
