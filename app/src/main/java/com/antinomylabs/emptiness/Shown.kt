package com.antinomylabs.emptiness

import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TextStyle
import com.termux.terminal.WcWidth

/** Something Emptiness wants to know, and the key for each answer. */
data class Question(val text: String, val answers: List<Pair<Char, String>>)

/** What stands in a terminal that can be tapped. Rows count from the top of the screen, and those before it are negative. */
class Shown(private val emulator: TerminalEmulator) {
    private val screen = emulator.screen
    private val rows = -screen.activeTranscriptRows until emulator.mRows

    private fun text(row: Int): String = if (row in rows) screen.getSelectedText(0, row, emulator.mColumns, row) else ""

    /**
     * The rows of a list, such as that of the commands. Emptiness says below it which keys are for it. In a low window a
     * part of it can be above the screen.
     */
    private val list: IntRange by lazy {
        val first = maxOf(rows.first, -LONGEST_LIST)
        val keys = (rows.last downTo first).firstOrNull { text(it).startsWith(KEYS) } ?: first
        val entries = (keys - 1 downTo first).takeWhile { text(it).startsWith("  ") }
        keys - entries.size until keys
    }

    /** Only the chosen entry is filled from one side to the other. */
    private fun isChosen(row: Int) = listOf(0, emulator.mColumns - 1)
        .all { TextStyle.decodeBackColor(screen.getStyleAt(row, it)) != TextStyle.COLOR_INDEX_BACKGROUND }

    /** How far below the chosen entry of a list this row is, when it is an entry too. */
    fun stepsTo(row: Int): Int? = list.takeIf { row in it }?.firstOrNull(::isChosen)?.let { row - it }

    fun question(): Question? {
        val answers = list.mapNotNull { ANSWER.matchEntire(text(it)) }
            .map { it.groupValues[1].single().lowercaseChar() to it.groupValues[2].replaceFirstChar(Char::uppercase) }
        val title = (list.first - 1 downTo rows.first).firstOrNull { text(it).startsWith(TITLE) }
        if (answers.isEmpty() || title == null) return null
        return Question((title until list.first).joinToString("\n") { text(it).trim() }.removePrefix(TITLE).trim(), answers)
    }

    /**
     * The name of a picture at this place: 2 in `[Image 2]`. Below that name Emptiness draws the picture in points, and
     * those rows lead to it too.
     */
    fun picture(column: Int, row: Int): String? {
        var named = row
        while (named > rows.first && row - named <= LONGEST_PICTURE && isPoints(text(named))) named--
        val names = PICTURE.findAll(text(named))
        if (named < row) return names.firstOrNull()?.groupValues?.get(1)
        val tapped = letterAt(text(row), column)
        return names.firstOrNull { tapped in it.range }?.groupValues?.get(1)
    }

    private fun isPoints(text: String) = text.isNotBlank() && text.all { it == '▀' || it == ' ' }

    /** The address of a page at this place. It may go on in the rows below. */
    fun link(column: Int, row: Int): String? {
        var first = row
        while (row - first < LONGEST_LINK && goesOn(first - 1)) first--
        var last = row
        while (last - row < LONGEST_LINK && goesOn(last)) last++
        val joined = StringBuilder()
        var tapped = -1
        for (one in first..last) {
            val text = text(one)
            // What goes on begins as far in as the text it belongs to.
            val words = if (one == first) text else text.trimStart()
            if (one == row) tapped = joined.length + letterAt(text, column) - (text.length - words.length)
            joined.append(words)
        }
        val link = LINK.findAll(joined).firstOrNull { tapped in it.range }?.value ?: return null
        return withoutEnd(link)
    }

    private fun goesOn(row: Int) = widthOf(text(row)) == emulator.mColumns && text(row + 1).isNotBlank()

    private fun widthOf(text: String) = text.codePoints().map(WcWidth::width).sum()

    /** Which letter of a row stands in a column. Chinese ones take two. */
    private fun letterAt(text: String, column: Int): Int {
        var width = 0
        return text.indices.firstOrNull { i ->
            if (!text[i].isLowSurrogate()) width += WcWidth.width(text.codePointAt(i))
            width > column
        } ?: text.length
    }

    /** Without what belongs to the sentence around it. */
    private fun withoutEnd(link: String): String {
        val end = link.last()
        val isOver = end in ".,;:!?'*_" || end == ')' && link.count { it == '(' } < link.count { it == ')' }
        return if (isOver) withoutEnd(link.dropLast(1)) else link
    }

    private companion object {
        const val KEYS = "  ↑↓ move"
        const val TITLE = "■ "
        const val LONGEST_LINK = 12
        const val LONGEST_LIST = 30
        const val LONGEST_PICTURE = 16
        val ANSWER = Regex("""  \(([A-Z0-9])\) (.+)""")
        val PICTURE = Regex("""\[Image ([^\]]+)]""")
        val LINK = Regex("""https?://[A-Za-z0-9\-._~:/?#@!$&'()*+,;=%]+""")
    }
}
