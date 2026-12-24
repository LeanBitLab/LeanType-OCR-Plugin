// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.ocr.plugin

internal class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val centerY get() = (top + bottom) / 2
    val area get() = (right - left) * (bottom - top)
}

/** [box] is upright: the tilt of the photo is taken out, so neighbouring lines do not overlap. */
internal class Line(val text: String, val box: Box?, val score: Int) {
    val length = text.count { !it.isWhitespace() }
}

/** Starts with the best pass, in its own reading order, and adds what the other passes read better or alone. */
internal fun mergeLines(results: List<List<Line>>): List<Line> {
    val passes = results.sortedByDescending { pass -> pass.sumOf { it.score } }
    val merged = passes.first().toMutableList()
    passes.drop(1).forEach { addPass(merged, it) }
    return merged
}

/** Lines are only compared with lines of other passes: one pass reads each line of the image once. */
private fun addPass(merged: MutableList<Line>, pass: List<Line>) {
    val before = merged.toList()
    val left = pass.toMutableList()
    while (left.isNotEmpty()) {
        // all lines of both sides that cover the same area, for example a full line and its two halves
        val theirs = mutableSetOf(left.removeAt(0))
        var ours: List<Line>
        do {
            ours = before.filter { line -> theirs.any { isSameLine(line, it) } }
            val more = left.filter { line -> ours.any { isSameLine(it, line) } }
            theirs += more
            left -= more.toSet()
        } while (more.isNotEmpty())

        val winners = pass.filter { it in theirs }
        if (ours.isEmpty()) {
            winners.forEach { merged.add(placeFor(it, merged), it) }
        } else if (isBetter(winners, ours)) {
            val start = merged.indexOf(ours.first())
            merged.removeAll(ours.toSet())
            merged.addAll(start, winners)
        }
    }
}

private fun isBetter(new: List<Line>, current: List<Line>): Boolean {
    val newLength = new.sumOf { it.length }
    val currentLength = current.sumOf { it.length }
    // one short misreading must not swallow several real lines, whatever its script scores
    if (current.size > 1 && newLength * 2 < currentLength) return false
    if (new.size > 1 && currentLength * 2 < newLength) return true
    val newScore = new.sumOf { it.score }
    val currentScore = current.sumOf { it.score }
    return newScore > currentScore || (newScore == currentScore && newLength > currentLength)
}

/** After the last line above it in the same column, else before the first one below it, else at the end. */
private fun placeFor(line: Line, merged: List<Line>): Int {
    val box = line.box ?: return merged.size
    fun sameColumn(other: Box) = other.left < box.right && box.left < other.right
    val above = merged.indexOfLast { it.box != null && sameColumn(it.box) && it.box.centerY <= box.centerY }
    if (above != -1) return above + 1
    val below = merged.indexOfFirst { it.box != null && sameColumn(it.box) }
    return if (below != -1) below else merged.size
}

private fun isSameLine(lineA: Line, lineB: Line): Boolean {
    val boxA = lineA.box
    val boxB = lineB.box
    // the same text at another place is a line of its own
    if (boxA == null || boxB == null) return lineA.text.equals(lineB.text, ignoreCase = true)

    val sharedWidth = minOf(boxA.right, boxB.right) - maxOf(boxA.left, boxB.left)
    val sharedHeight = minOf(boxA.bottom, boxB.bottom) - maxOf(boxA.top, boxB.top)
    if (sharedWidth <= 0 || sharedHeight <= 0) return false
    val minArea = minOf(boxA.area, boxB.area)
    return minArea > 0 && sharedWidth * sharedHeight / minArea > 0.4f
}
