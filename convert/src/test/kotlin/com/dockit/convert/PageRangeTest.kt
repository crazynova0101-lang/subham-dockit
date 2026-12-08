package com.dockit.convert

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PageRangeTest {
    @Test
    fun parses_lists_and_ranges() {
        assertEquals(listOf(0..2, 4..4, 7..9), PageRange.parse("1-3, 5, 8-", 10))
        assertEquals(listOf(0..2), PageRange.parse("-3", 10))
        assertEquals(listOf(0..9), PageRange.parse("all", 10))
        assertEquals(listOf(1..1, 3..3), PageRange.parse(" 2 ; 4 ,", 4))
    }

    @Test
    fun rejects_bad_input() {
        assertThrows(IllegalArgumentException::class.java) { PageRange.parse("", 5) }
        assertThrows(IllegalArgumentException::class.java) { PageRange.parse("0", 5) }
        assertThrows(IllegalArgumentException::class.java) { PageRange.parse("6", 5) }
        assertThrows(IllegalArgumentException::class.java) { PageRange.parse("4-2", 5) }
        assertThrows(IllegalArgumentException::class.java) { PageRange.parse("a-b", 5) }
    }

    @Test
    fun pages_and_chunks() {
        assertEquals(listOf(0, 1, 2, 5), PageRange.pages(listOf(0..2, 1..1, 5..5)))
        assertEquals(listOf(0..1, 2..3, 4..4), PageRange.chunks(5, 2))
    }
}
