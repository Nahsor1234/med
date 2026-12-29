package com.example

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShownTest {
    @Test fun hidesDeletedPresetsButNeverOff() {
        val all = listOf(OFF, "Cinema", "Vivid")
        assertEquals(listOf(OFF, "Vivid"), shownPresets(all, setOf(OFF, "Cinema")) { it })
        assertEquals(all, shownPresets(all, emptySet()) { it })
    }

    @Test fun filtersExtensionsByType() {
        assertTrue(hasKind(null, ALL_KINDS))
        assertFalse(hasKind(null, "Anime"))
        assertTrue(hasKind(listOf("AnimeMovie"), "Anime"))
        assertTrue(hasKind(listOf("AnimeMovie"), "Movies"))
        assertFalse(hasKind(listOf("Live"), "Series"))
    }
}
