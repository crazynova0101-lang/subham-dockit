package com.dockit.convert

/**
 * Parses page selections such as "1-3, 5, 8-" (1-based, inclusive) into 0-based ranges.
 * "8-" means "page 8 to the end", "-3" means "pages 1 to 3", "all" or "*" selects every page.
 */
object PageRange {

    fun parse(spec: String, pageCount: Int): List<IntRange> {
        require(pageCount > 0) { "The PDF has no pages" }
        val text = spec.trim().lowercase()
        if (text.isEmpty()) throw IllegalArgumentException("Enter pages, e.g. 1-3, 5")
        if (text == "all" || text == "*") return listOf(0 until pageCount)
        val result = ArrayList<IntRange>()
        for (raw in text.split(',', ';')) {
            val part = raw.trim()
            if (part.isEmpty()) continue
            val range = if (part.contains('-')) {
                val (a, b) = part.split('-', limit = 2).map { it.trim() }
                val start = if (a.isEmpty()) 1 else a.toIntOrNull() ?: bad(part)
                val end = if (b.isEmpty()) pageCount else b.toIntOrNull() ?: bad(part)
                if (start > end) throw IllegalArgumentException("'$part': start is after end")
                start..end
            } else {
                val n = part.toIntOrNull() ?: bad(part)
                n..n
            }
            if (range.first < 1 || range.last > pageCount) {
                throw IllegalArgumentException("'$part' is outside 1-$pageCount")
            }
            result.add((range.first - 1)..(range.last - 1))
        }
        if (result.isEmpty()) throw IllegalArgumentException("Enter pages, e.g. 1-3, 5")
        return result
    }

    /** Flattens ranges into page indices, keeping order and dropping duplicates. */
    fun pages(ranges: List<IntRange>): List<Int> = LinkedHashSet<Int>().apply { ranges.forEach { addAll(it) } }.toList()

    /** Splits [pageCount] pages into chunks of [size]. */
    fun chunks(pageCount: Int, size: Int): List<IntRange> {
        require(size > 0) { "Chunk size must be at least 1" }
        return (0 until pageCount step size).map { it until minOf(it + size, pageCount) }
    }

    private fun bad(part: String): Nothing = throw IllegalArgumentException("'$part' is not a valid page")
}
