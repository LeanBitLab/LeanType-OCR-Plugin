// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.ocr.plugin

import org.junit.Assert.assertEquals
import org.junit.Test

class LineMergerTest {
    private fun line(text: String, left: Int, top: Int, right: Int, score: Int = text.length) =
        Line(text, Box(left.toFloat(), top.toFloat(), right.toFloat(), top + 20f), score)

    private fun merge(vararg passes: List<Line>) = mergeLines(passes.toList()).map { it.text }

    @Test
    fun sameLineOfTwoPassesIsKeptOnce() {
        assertEquals(listOf("hello"), merge(listOf(line("hello", 0, 0, 100)), listOf(line("hel1", 0, 1, 98))))
    }

    @Test
    fun repeatedTextAtAnotherPlaceIsKept() {
        val pass = listOf(line("Total", 0, 0, 100), line("Total", 0, 50, 100))
        assertEquals(listOf("Total", "Total"), merge(pass, pass))
    }

    @Test
    fun columnsKeepTheReadingOrderOfThePass() {
        val pass = listOf(line("left 1", 0, 0, 100), line("left 2", 0, 30, 100), line("right 1", 200, 0, 300), line("right 2", 200, 30, 300))
        assertEquals(listOf("left 1", "left 2", "right 1", "right 2"), merge(pass, emptyList()))
    }

    @Test
    fun aLineOnlyTheOtherPassReadsGoesBetweenItsNeighbours() {
        val best = listOf(line("first line", 0, 0, 100), line("third line", 0, 60, 100))
        assertEquals(listOf("first line", "second", "third line"), merge(best, listOf(line("second", 0, 30, 100))))
    }

    @Test
    fun aBetterReadingReplacesTheLineInPlace() {
        val latin = listOf(line("a long latin line", 0, 0, 200), line("fHE", 0, 30, 100), line("last", 0, 60, 100))
        assertEquals(listOf("a long latin line", "你好", "last"), merge(latin, listOf(line("你好", 0, 30, 100, 10))))
    }

    @Test
    fun oneShortMisreadingDoesNotSwallowSeveralLines() {
        val halves = listOf(line("the first half", 0, 0, 100), line("the other half", 100, 0, 200))
        val rest = line("a line that only the best pass reads", 0, 60, 200)
        val misread = listOf(line("你好你好你好", 0, 0, 200, 30))
        // the misreading is in the second pass
        assertEquals(listOf("the first half", "the other half", rest.text), merge(halves + rest, misread))
        // the misreading is in the best pass
        assertEquals(listOf("the first half", "the other half"), merge(halves, misread))
    }

    @Test
    fun passesWithoutLines() {
        assertEquals(emptyList<String>(), merge(emptyList(), emptyList()))
    }
}
