package com.termux.ide.treesitter

/** An LF snapshot for the indentation provider, without a second editable Sora document. */
internal class IndentText(private val source: String) {
    private val lineStarts = IntArray(minOf(source.length + 1, 8193))
    val length get() = source.length
    var lineCount = 1
        private set

    init {
        var separator = source.indexOf('\n')
        while (separator >= 0 && lineCount < lineStarts.size) {
            lineStarts[lineCount++] = separator + 1
            separator = source.indexOf('\n', separator + 1)
        }
    }

    fun isEmpty() = source.isEmpty()

    fun lineOf(offset: Int): Int {
        val index = lineStarts.binarySearch(offset, toIndex = lineCount)
        return if (index >= 0) index else -index - 2
    }

    fun lineStart(line: Int) = lineStarts[line]

    fun getLine(line: Int): String {
        val end = if (line + 1 < lineCount) lineStart(line + 1) - 1 else length
        return source.substring(lineStart(line), end)
    }
}
