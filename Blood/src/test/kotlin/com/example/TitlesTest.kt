package com.example

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TitlesTest {
    private fun entry(source: String, name: String, year: Int?, type: String = "series", vararg other: String) =
        Entry(source, type, "$source-$name-$year", name, listOf(name) + other, year, null)

    @Test fun normalizesSpecialSpellings() {
        for (title in listOf("Ranma ½", "Ranma½", "Ranma 1/2")) assertEquals("ranma 12", normalize(title))
        assertEquals("high school dxd", normalize("High School D×D"))
    }

    @Test fun removesReleaseTags() {
        assertEquals(CleanTitle("Dark", 2017), cleanTitle("Download Dark (2017) Season 1 Hindi Dubbed 720p WEB-DL"))
        assertEquals("The English", cleanTitle("The English").title)
    }

    @Test fun readsLanguages() {
        assertEquals(setOf("Hindi", "English"), languagesOf("Server [Hin-Eng]", ""))
        assertEquals(setOf("Japanese"), languagesOf("Japanese English Sub", ""))
        assertEquals(setOf("Tamil"), languagesOf("Server 1", "Movie Tamil"))
    }

    @Test fun matchesOnlyExactSeasonNames() {
        assertEquals(1, matchSeason("Dark Season 2", listOf("Dark"), 2))
        assertEquals(3, matchSeason("Dark", listOf("Dark"), 3))
        assertNull(matchSeason("High School DxD New", listOf("High School DxD"), 1))
        assertEquals(mapOf(2 to listOf("X New", "X 2nd Season")),
            seasonAliases(listOf("X"), listOf(listOf("X New", "X 2nd Season"))))
    }

    @Test fun removesDoublesAndPutsExactNamesFirst() {
        val (matching, kept) = pickTitles(
            listOf(
                entry("cinemeta", "Dark Matter", 2015),
                entry("cinemeta", "Dark", 2017),
                entry("kitsu", "Dāku", 2018, other = arrayOf("Dark")), // same as the line above
                entry("cinemeta", "Dark", 2017, type = "movie"),
                entry("cinemeta", "Dark", 1990),
                entry("cinemeta", "Darkness", 2017)
            ), "dark"
        )
        assertEquals(5, matching)
        assertEquals(
            listOf("cinemeta-Dark-2017", "cinemeta-Dark-2017", "cinemeta-Dark-1990", "cinemeta-Dark Matter-2015"),
            kept.map { it.id }
        )
    }

    @Test fun hidesASecretSplitBetweenPieces() {
        val text = StringBuilder("AI REPLY ")
        for (piece in listOf("abc sk-12", "34", "5678 end")) appendHidden(text, piece, listOf("sk-12345678"), 1000)
        assertEquals("AI REPLY abc *** end", text.toString())
    }

    @Test fun limitsTheLengthOfAGrowingEntry() {
        val text = StringBuilder()
        appendHidden(text, "abcdef", emptyList(), 4)
        appendHidden(text, "gh", emptyList(), 4)
        assertEquals("abcd", text.toString())
    }
}
