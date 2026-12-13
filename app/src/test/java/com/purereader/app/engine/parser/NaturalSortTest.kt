package com.purereader.app.engine.parser

import org.junit.Assert.assertEquals
import org.junit.Test

class NaturalSortTest {

    @Test
    fun sortsMultiPartNovelNamesNaturally() {
        val raw = listOf(
            "修仙传 第10部.txt",
            "修仙传 第2部.txt",
            "修仙传 第1部.txt",
            "修仙传 第11部.txt",
            "修仙传 第3部.txt"
        )
        val sorted = raw.sortedWith(NaturalSortComparator)
        assertEquals(
            listOf(
                "修仙传 第1部.txt",
                "修仙传 第2部.txt",
                "修仙传 第3部.txt",
                "修仙传 第10部.txt",
                "修仙传 第11部.txt"
            ),
            sorted
        )
    }

    @Test
    fun sortsZeroPaddedAndEnglishParts() {
        val raw = listOf("10.epub", "02.epub", "001.epub", "2.epub", "Part 11", "Part 2")
        val sorted = raw.sortedWith(NaturalSortComparator)
        assertEquals(
            listOf("001.epub", "02.epub", "2.epub", "10.epub", "Part 2", "Part 11"),
            sorted
        )
    }
}
