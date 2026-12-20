package com.antinomylabs.emptiness

import android.system.Os
import android.system.OsConstants
import com.termux.terminal.TerminalSession
import java.io.File

/** A terminal that is open: Emptiness in a conversation, or the person's own command line. */
class Open(val project: String, val isShell: Boolean, start: Start, folder: File, client: SessionClient) {
    val terminal = TerminalSession(start.program, folder.path, start.arguments, start.environment, SCROLLBACK, client)

    /** It is at work while nobody looks. */
    var works = false
        private set

    /** It is in the middle of a picture. Emptiness hides the cursor for as long as that takes. */
    val isDrawing get() = !isShell && terminal.emulator?.isCursorEnabled == false

    /** What Emptiness believes, which begins with somebody looking. */
    private var watched = true

    /** Says to Emptiness what a terminal says when its window is left. From then on it rings when it is done. */
    fun watch(looks: Boolean) {
        val emulator = terminal.emulator
        if (isShell || looks == watched || emulator == null || !terminal.isRunning) return
        watched = looks
        terminal.write(if (looks) "\u001b[I" else "\u001b[O")
        // It shows this for as long as it works.
        works = !looks && emulator.run { screen.getSelectedText(0, 0, mColumns, mRows) }.contains("(ESC) STOP")
    }

    fun onBell() {
        works = false
    }

    /**
     * When the window becomes lower, parts of the first picture of Emptiness stay behind. It is drawn anew then, but only
     * while nothing has followed it: this empties the window.
     */
    fun cleanOpening() {
        val emulator = terminal.emulator
        if (isShell || emulator == null || emulator.cursorRow < 2) return
        val above = emulator.run { screen.getSelectedText(0, 0, mColumns, cursorRow - 2) }.lines()
        val title = above.indexOfLast { "Emptiness v" in it }
        // Whatever follows begins in the first column. The rest of an input line may have stayed behind, too.
        val isLast = above.drop(title + 1).all { it.isBlank() || it.startsWith("  ") || it.startsWith(InputLine.PROMPT) }
        if (title >= 0 && isLast) terminal.write("\u000c")
    }

    /** Whether a program runs in here. proot traces all of them. */
    fun holds(process: File): Boolean {
        val status = runCatching { File(process, "status").readText() }.getOrDefault("")
        return terminal.pid > 0 && "TracerPid:\t${terminal.pid}\n" in status
    }

    /** The person wanted it to end. */
    var isEnding = false
        private set

    /** Ends it with everything it started. What was said is kept. */
    fun end() {
        isEnding = true
        // On this signal proot ends all that runs in it. On most others it does nothing.
        if (terminal.isRunning && terminal.pid > 0) Os.kill(terminal.pid, OsConstants.SIGQUIT)
    }

    /**
     * The conversation that is open here. The person can go to another one with `/new` or `/resume`, so it is found by the
     * file that Emptiness keeps locked.
     */
    fun conversation(): String? {
        if (isShell || terminal.pid <= 0) return null
        val mine = File("/proc").listFiles { file -> file.name.all(Char::isDigit) }.orEmpty().filter(::holds)
        return mine.flatMap { File(it, "fd").listFiles().orEmpty().toList() }.firstNotNullOfOrNull { file ->
            runCatching { Os.readlink(file.path) }.getOrNull()?.let(LOCK::find)?.groupValues?.get(1)
        }
    }

    private companion object {
        const val SCROLLBACK = 5_000
        val LOCK = Regex("""/sessions/([^/]+)/\.state/lock$""")
    }
}
