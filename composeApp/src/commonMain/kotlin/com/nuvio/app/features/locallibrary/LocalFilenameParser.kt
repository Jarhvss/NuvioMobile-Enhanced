package com.nuvio.app.features.locallibrary

/**
 * Turns release-style file names into title, year and episode numbers.
 * Pure Kotlin so it is unit-testable (see LocalFilenameParserTest).
 */
object LocalFilenameParser {

    private val videoExtensions = setOf(
        "mkv", "mp4", "m4v", "avi", "mov", "wmv", "ts", "m2ts", "webm", "flv", "mpg", "mpeg",
    )

    // S01E02, S01E02E03, S01E02-E04, s1e2
    private val seasonEpisode = Regex(
        """(?i)\bS(\d{1,2})[ ._-]?E(\d{1,3})((?:[ ._-]?E?\d{1,3})*)\b""",
    )

    // 1x02
    private val crossFormat = Regex("""(?i)\b(\d{1,2})x(\d{2,3})\b""")

    // "Season 1 Episode 2" / "Season 1 - Episode 2"
    private val wordFormat = Regex(
        """(?i)\bSeason[ ._-]?(\d{1,2})[ ._-]*Episode[ ._-]?(\d{1,3})\b""",
    )

    private val year = Regex("""[(\[.\s_-]((?:19|20)\d{2})(?=[)\].\s_-]|$)""")

    // Tokens that mark the end of the title in scene-style names.
    private val junkStart = Regex(
        """(?i)[ ._-](2160p|1080p|720p|480p|4k|uhd|bluray|blu-ray|bdrip|brrip|web-?dl|webrip|hdtv|dvdrip|remux|""" +
            """x264|x265|h\.?264|h\.?265|hevc|av1|hdr10?|hdr|dv|dolby|atmos|truefrench|french|vff|vfq|vostfr|multi|""" +
            """proper|repack|extended|unrated|directors?\.?cut|imax)\b""",
    )

    private val bracketed = Regex("""[\[(][^\])]*[\])]""")

    fun parse(fileName: String, folderHints: List<String> = emptyList()): ParsedLocalName {
        val base = stripExtension(fileName)

        wordFormat.find(base)?.let { m ->
            return episodeResult(base, m, m.groupValues[1].toInt(), m.groupValues[2].toInt(), emptyList(), folderHints)
        }
        seasonEpisode.find(base)?.let { m ->
            val extras = Regex("""\d{1,3}""").findAll(m.groupValues[3]).map { it.value.toInt() }.toList()
            return episodeResult(base, m, m.groupValues[1].toInt(), m.groupValues[2].toInt(), extras, folderHints)
        }
        crossFormat.find(base)?.let { m ->
            return episodeResult(base, m, m.groupValues[1].toInt(), m.groupValues[2].toInt(), emptyList(), folderHints)
        }

        // Movie (or an unnumbered file): take the title before the year or junk.
        val yearMatch = year.find(base)
        val cut = listOfNotNull(
            yearMatch?.range?.first,
            junkStart.find(base)?.range?.first,
        ).minOrNull() ?: base.length
        var title = cleanTitle(base.substring(0, cut))
        if (title.isBlank()) title = cleanTitle(folderHints.lastOrNull().orEmpty())
        return ParsedLocalName(
            title = title.ifBlank { cleanTitle(base) },
            year = yearMatch?.groupValues?.get(1)?.toInt(),
        )
    }

    private fun episodeResult(
        base: String,
        match: MatchResult,
        season: Int,
        episode: Int,
        extras: List<Int>,
        folderHints: List<String>,
    ): ParsedLocalName {
        var title = cleanTitle(base.substring(0, match.range.first))
        if (title.isBlank()) {
            // "S01E02 - Pilot.mkv" inside "Show Name (2019)/Season 1": use the show folder.
            title = folderHints.asReversed()
                .map { cleanTitle(it) }
                .firstOrNull { it.isNotBlank() && !it.matches(Regex("""(?i)season\s*\d+|specials?|s\d{1,2}""")) }
                .orEmpty()
        }
        val yearInTitle = year.find(" $title ")?.groupValues?.get(1)?.toInt()
            ?: year.find(base)?.groupValues?.get(1)?.toInt()
        val cleaned = title.replace(Regex("""\s*\b(?:19|20)\d{2}\b\s*$"""), "").trim()
        return ParsedLocalName(
            title = cleaned.ifBlank { title },
            year = yearInTitle,
            season = season,
            episode = episode,
            extraEpisodes = extras.filter { it != episode },
        )
    }

    internal fun cleanTitle(raw: String): String =
        raw.replace(bracketed, " ")
            .replace('.', ' ')
            .replace('_', ' ')
            .replace(Regex("""\s+-\s*$"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '-', '.')

    private fun stripExtension(fileName: String): String {
        val name = fileName.substringAfterLast('/').trim()
        val ext = name.substringAfterLast('.', "").lowercase()
        return if (ext in videoExtensions) name.dropLast(ext.length + 1) else name
    }

    fun isVideoFile(fileName: String): Boolean =
        fileName.substringAfterLast('.', "").lowercase() in videoExtensions
}
