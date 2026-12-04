package com.nuvio.app.features.locallibrary

import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.catalog.fetchCatalogPage
import com.nuvio.app.features.home.MetaPreview
import kotlinx.coroutines.CancellationException

/** One search hit from an addon catalog, with where it came from. */
data class LocalMatchCandidate(
    val preview: MetaPreview,
    val addonManifestUrl: String,
    val score: Double,
)

/**
 * Finds the addon item that best fits a parsed file name by running the addons' own
 * catalog search (the same `search` extra the Search tab uses).
 */
object LocalLibraryMatcher {
    const val AutoAcceptScore = 0.78

    suspend fun search(
        parsed: ParsedLocalName,
        addons: List<ManagedAddon>,
        queryOverride: String? = null,
    ): List<LocalMatchCandidate> {
        val query = (queryOverride ?: parsed.title).trim()
        if (query.isBlank()) return emptyList()
        val wantedType = if (parsed.isEpisode) "series" else "movie"

        val out = mutableListOf<LocalMatchCandidate>()
        for (addon in addons) {
            if (!addon.enabled) continue
            val manifest = addon.manifest ?: continue
            for (catalog in manifest.catalogs) {
                if (!catalog.supportsSearch()) continue
                // With a manual query the user may be correcting the type, so allow every type then.
                if (queryOverride.isNullOrBlank() && !catalog.type.equals(wantedType, ignoreCase = true)) continue
                val page = try {
                    fetchCatalogPage(
                        manifestUrl = manifest.transportUrl,
                        type = catalog.type,
                        catalogId = catalog.id,
                        search = query,
                        maxItems = 15,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    continue
                }
                page.items.forEach { item ->
                    out += LocalMatchCandidate(
                        preview = item,
                        addonManifestUrl = addon.manifestUrl,
                        score = score(parsed, query, item),
                    )
                }
            }
        }
        // Same title can come from several addons; keep the best-scoring copy per id.
        return out.groupBy { it.preview.id }
            .map { (_, hits) -> hits.maxBy { it.score } }
            .sortedByDescending { it.score }
    }

    internal fun score(parsed: ParsedLocalName, query: String, item: MetaPreview): Double {
        val a = tokens(query)
        val b = tokens(item.name)
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val common = a.intersect(b).size.toDouble()
        val jaccard = common / a.union(b).size.toDouble()
        var s = if (normalize(query) == normalize(item.name)) 1.0 else jaccard * 0.9

        val itemYear = item.releaseInfo?.let { Regex("""(19|20)\d{2}""").find(it)?.value?.toInt() }
        if (parsed.year != null && itemYear != null) {
            s += when (kotlin.math.abs(parsed.year - itemYear)) {
                0 -> 0.15
                1 -> 0.05
                else -> -0.25
            }
        }
        val typeOk = item.type.equals(if (parsed.isEpisode) "series" else "movie", ignoreCase = true)
        if (!typeOk) s -= 0.2
        return s.coerceIn(0.0, 1.0)
    }

    private fun normalize(value: String): String =
        value.lowercase().replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

    private val stopWords = setOf("the", "a", "an", "le", "la", "les", "l", "un", "une", "des", "de", "du", "and", "et")

    private fun tokens(value: String): Set<String> =
        normalize(value).split(' ').filter { it.isNotBlank() && it !in stopWords }.toSet()

    private fun AddonCatalog.supportsSearch(): Boolean =
        extra.any { it.name == "search" } && extra.none { it.isRequired && it.name != "search" }
}
