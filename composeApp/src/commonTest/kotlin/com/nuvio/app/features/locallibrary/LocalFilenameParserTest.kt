package com.nuvio.app.features.locallibrary

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocalFilenameParserTest {
    @Test
    fun sceneMovie() {
        val p = LocalFilenameParser.parse("Fight.Club.1999.1080p.BluRay.x264-GROUP.mkv")
        assertEquals("Fight Club", p.title)
        assertEquals(1999, p.year)
        assertTrue(!p.isEpisode)
    }

    @Test
    fun movieWithParenYear() {
        val p = LocalFilenameParser.parse("The Matrix (1999).mp4")
        assertEquals("The Matrix", p.title)
        assertEquals(1999, p.year)
    }

    @Test
    fun movieWithoutYear() {
        val p = LocalFilenameParser.parse("Amelie.TRUEFRENCH.1080p.WEB-DL.mkv")
        assertEquals("Amelie", p.title)
        assertNull(p.year)
    }

    @Test
    fun episodeSxxExx() {
        val p = LocalFilenameParser.parse("Breaking.Bad.S02E05.720p.HDTV.mkv")
        assertEquals("Breaking Bad", p.title)
        assertEquals(2, p.season)
        assertEquals(5, p.episode)
    }

    @Test
    fun multiEpisode() {
        val p = LocalFilenameParser.parse("Show.Name.S01E01E02.mkv")
        assertEquals(1, p.episode)
        assertEquals(listOf(2), p.extraEpisodes)
    }

    @Test
    fun crossFormat() {
        val p = LocalFilenameParser.parse("Show Name 3x07 - Title.avi")
        assertEquals("Show Name", p.title)
        assertEquals(3, p.season)
        assertEquals(7, p.episode)
    }

    @Test
    fun episodeUsesFolderForTitle() {
        val p = LocalFilenameParser.parse("S01E02 - Pilot.mkv", listOf("Dark (2017)", "Season 1"))
        assertEquals("Dark", p.title)
        assertEquals(1, p.season)
        assertEquals(2, p.episode)
    }

    @Test
    fun episodeYearInTitle() {
        val p = LocalFilenameParser.parse("Doctor.Who.2005.S03E01.mkv")
        assertEquals("Doctor Who", p.title)
        assertEquals(2005, p.year)
    }
}
