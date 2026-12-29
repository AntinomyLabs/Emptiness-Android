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

    val hasList get() = !list.isEmpty()

    /** Only the chosen entry is filled from one side to the other. */
    private fun isChosen(row: Int) = listOf(0, emulator.mColumns - 1)
        .all { TextStyle.decodeBackColor(screen.getStyleAt(row, it)) != TextStyle.COLOR_INDEX_BACKGROUND }

    /** The provider above its models. */
    private fun isHeading(row: Int) = color(TITLE.length, row) == AZURE

    private fun color(column: Int, row: Int) = TextStyle.decodeForeColor(screen.getStyleAt(row, column))

    /** How far below the chosen entry of a list this row is, when it is an entry too. */
    fun stepsTo(row: Int): Int? {
        if (row !in list) return null
        val entries = list.filterNot(::isHeading)
        val chosen = entries.indexOfFirst(::isChosen)
        return if (row in entries && chosen >= 0) entries.indexOf(row) - chosen else null
    }

    /** The cursor is in the talk on the side, which `/btw` opens below the conversation. */
    val isAside get() = text(emulator.cursorRow).startsWith(InputLine.PROMPT) && color(0, emulator.cursorRow) == LOTUS

    /** What a key writes that a row names for what it offers, such as to close it. */
    fun key(row: Int): String? = text(row).let { row -> KEYS_NAMED.firstOrNull { (hint, _) -> hint.matches(row) }?.second }

    fun question(): Question? {
        val answers = list.mapNotNull { ANSWER.matchEntire(text(it)) }
            .map { it.groupValues[1].single().lowercaseChar() to it.groupValues[2].replaceFirstChar(Char::uppercase) }
        val title = (list.first - 1 downTo rows.first).firstOrNull { text(it).startsWith(TITLE) }
        if (answers.isEmpty() || title == null) return null
        return Question((title until list.first).joinToString("\n") { text(it).trim() }.removePrefix(TITLE).trim(), answers)
    }

    /** The last message of the person that begins before this row, or else the beginning. */
    fun messageBefore(row: Int): Int =
        (minOf(row, emulator.mRows) - 1 downTo rows.first).firstOrNull { MESSAGE.matches(text(it)) } ?: rows.first

    /**
     * The name of a picture at this place: 2 in `[Image 2]`. Below that name Emptiness draws the picture in points, and
     * those rows lead to it too.
     */
    fun picture(column: Int, row: Int): String? {
        var named = row
        while (named > rows.first && row - named <= LONGEST_PICTURE && isPoints(text(named))) named--
        val names = PICTURE.findAll(text(named))
        if (named < row) return names.firstOrNull()?.groupValues?.get(1)
        val tapped = text(row).letterAt(column)
        return names.firstOrNull { tapped in it.range }?.groupValues?.get(1)
    }

    private fun isPoints(text: String) = text.isNotBlank() && text.all { it == '▀' || it == ' ' }

    /** The address of a page at this place. It may go on in the rows below. */
    fun link(column: Int, row: Int): String? {
        val (joined, tapped) = around(column, row)
        val link = LINK.findAll(joined).firstOrNull { tapped in it.range }?.value ?: return null
        return withoutEnd(link)
    }

    /**
     * What may be the path of a file at this place, the most likely first: from `/`, from the home folder or from the
     * project. Around it may be Chinese, which a name can hold too.
     */
    fun paths(column: Int, row: Int): List<String> {
        val (joined, tapped) = around(column, row)
        return PATHS.mapNotNull { path -> path.findAll(joined).firstOrNull { tapped in it.range }?.value }
            .map(::withoutEnd).filter { it.any { letter -> letter == '.' || letter == '/' } }.distinct()
    }

    /** The text of this row and of those that it goes on in, and the place of the tap in it. */
    private fun around(column: Int, row: Int): Pair<String, Int> {
        var first = row
        while (row - first < LONGEST_LINK && goesOn(first - 1)) first--
        var last = row
        while (last - row < LONGEST_LINK && goesOn(last)) last++
        val joined = StringBuilder()
        var tapped = -1
        for (one in first..last) {
            // A letter that takes two columns goes to the next row whole. The terminal fills the column it leaves.
            val text = text(one).let { if (one < last && it.endsWith(' ') && startsWide(text(one + 1))) it.dropLast(1) else it }
            // What goes on begins as far in as the text it belongs to.
            val words = if (one == first) text else text.trimStart()
            if (one == row) tapped = joined.length + text.letterAt(column) - (text.length - words.length)
            joined.append(words)
        }
        return joined.toString() to tapped
    }

    /**
     * A row is full, or nearly: Emptiness keeps two columns free, and a Chinese letter may find room for only half of it.
     * Such a row ends where a space was, except beside a Chinese letter, and in a word that has the whole row for itself.
     */
    private fun goesOn(row: Int): Boolean {
        val text = text(row)
        val next = text(row + 1).trimStart()
        val free = emulator.mColumns - text.columns
        if (next.isEmpty() || free > 3) return false
        return free == 0 || isWide(text.codePointBefore(text.length)) || startsWide(next) || text.trimStart().lastIndexOf(' ') <= LONGEST_MARK
    }

    private fun startsWide(text: String) = text.isNotEmpty() && isWide(text.codePointAt(0))

    private fun isWide(letter: Int) = WcWidth.width(letter) == 2

    /** Without what belongs to the sentence around it. */
    private fun withoutEnd(link: String): String {
        val end = link.lastOrNull() ?: return link
        val isOver = end in ".,;:!?'*_/" || end == ')' && link.count { it == '(' } < link.count { it == ')' }
        return if (isOver) withoutEnd(link.dropLast(1)) else link
    }

    private companion object {
        const val KEYS = "  ↑↓ move"
        const val TITLE = "■ "
        const val LONGEST_LINK = 12
        const val LONGEST_LIST = 30
        const val LONGEST_PICTURE = 16
        const val LONGEST_MARK = 3 // before an entry of a list, as in `10. `

        /** The numbers of two colours, see Look. */
        const val AZURE = 111
        const val LOTUS = 183

        /** The first row of a message has only its number. */
        val MESSAGE = Regex("▎ +\\(\\d+\\) *")
        val KEYS_NAMED = listOf(
            Regex("── BY THE WAY .*\\(ESC\\) CLOSE ──") to "\u001b",
            Regex("↳ NEXT {2}.*\\(↑\\) EDIT") to "\u001b[A",
            InputLine.GUESS to "\t",
        )
        val ANSWER = Regex("""  \(([A-Z0-9])\) (.+)""")
        val PICTURE = Regex("""\[Image ([^\]]+)]""")
        val PATHS = listOf(Regex("""[\p{L}\p{N}._~/+\-@%]+"""), Regex("""[A-Za-z0-9._~/+\-@%]+"""))
        val LINK = Regex("""https?://[A-Za-z0-9\-._~:/?#@!$&'()*+,;=%]+""")
    }
}

/** How many columns of a terminal it takes. */
val String.columns get() = codePoints().map(WcWidth::width).sum()

/** Which letter of a row stands in a column. Chinese ones take two. */
fun String.letterAt(column: Int): Int {
    var width = 0
    return indices.firstOrNull { i ->
        if (!this[i].isLowSurrogate()) width += WcWidth.width(codePointAt(i))
        width > column
    } ?: length
}
