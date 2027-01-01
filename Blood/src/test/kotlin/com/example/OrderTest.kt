package com.example

import org.junit.Assert.assertEquals
import org.junit.Test

class OrderTest {
    @Test fun numberedThenWorkingThenRest() {
        val all = listOf("a", "b", "c", "d")
        assertEquals(listOf("d", "b", "c", "a"), startOrder(all, listOf("d", "b"), { it == "c" }) { it })
        assertEquals(all, startOrder(all, emptyList(), { false }) { it })
    }

    @Test fun removingANumberMovesLaterOnesUp() {
        assertEquals(listOf("a", "c"), toggleNumber(listOf("a", "b", "c"), "b"))
        assertEquals(listOf("a", "b"), toggleNumber(listOf("a"), "b"))
    }
}
