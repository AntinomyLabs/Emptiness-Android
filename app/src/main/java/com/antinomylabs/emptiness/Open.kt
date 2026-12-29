package com.antinomylabs.emptiness

import android.os.Handler
import android.os.Looper
import android.system.Os
import android.system.OsConstants
import com.termux.terminal.TerminalSession
import java.io.File

/** A terminal that is open: Emptiness in a conversation, or the person's own command line. */
class Open(val project: String, val isShell: Boolean, start: Start, folder: File, client: SessionClient, was: Conversation?) {
    val terminal = TerminalSession(start.program, folder.path, start.arguments, start.environment, SCROLLBACK, client)

    /** Emptiness says in the title of the terminal that it is at work. */
    val works get() = !isShell && terminal.title?.startsWith("●") == true

    /** It waits for the answer to a question. */
    val asks get() = !isShell && terminal.title?.startsWith("?") == true

    /** Emptiness does not listen yet, and what it is told would be lost. */
    val isStarting get() = !isShell && terminal.isRunning && terminal.title == null

    /** It ended by itself, and not as it should: something went wrong, or the phone has ended it. */
    val failed get() = !terminal.isRunning && terminal.exitStatus != 0 && !isEnding

    /** It is done, or has a question, and nobody has looked since. */
    var isNews = false

    /** What the person was writing when they went to another terminal. */
    var draft = ""

    /** When the last work began, or that which goes on. */
    var began = 0L
        private set
    private var started = false
    private var worked = false
    private var asked = false

    /** Whether work began or ended with this title, or a question. The first one says that Emptiness is there. */
    fun onTitle(): Boolean {
        if (works && !worked) began = System.currentTimeMillis()
        val changed = !started || works != worked || asks != asked
        started = true
        worked = works
        asked = asks
        return changed
    }

    /** It is in the middle of a picture. Emptiness hides the cursor for as long as that takes. */
    val isDrawing get() = !isShell && terminal.emulator?.isCursorEnabled == false

    /** What Emptiness believes, which begins with somebody looking. */
    private var watched = true

    /** Says to Emptiness what a terminal says when its window is left. From then on it rings when it is done. */
    fun watch(looks: Boolean) {
        // Before it has given the terminal a title, it would not understand.
        if (isShell || looks == watched || terminal.title == null || !terminal.isRunning) return
        watched = looks
        terminal.write(focus)
    }

    private val focus get() = if (watched) "\u001b[I" else "\u001b[O"

    private val shown get() = terminal.emulator?.let(::Shown)

    fun question(): Question? = if (asks) shown?.question() else null

    /** A list is open, such as that of the models. Its keys are those of the input line, which is not there meanwhile. */
    val lists get() = !isShell && shown?.hasList == true

    /** What is written goes into the talk on the side. */
    val isAside get() = !isShell && shown?.isAside == true

    /** Nothing else is in the place of the line. */
    val takesCommands get() = !isShell && !isStarting && !asks && !lists && !isAside

    /** Answers the question with this text, if it is still there. */
    fun answer(question: String, key: Char): Boolean {
        val isThere = question()?.text == question
        if (isThere) terminal.write(key.toString())
        return isThere
    }

    fun messageBefore(row: Int): Int? = if (isShell) null else shown?.messageBefore(row)

    fun link(column: Int, row: Int): String? = shown?.link(column, row)

    fun paths(column: Int, row: Int): List<String> = shown?.paths(column, row).orEmpty()

    fun picture(column: Int, row: Int): String? = if (isShell) null else shown?.picture(column, row)

    fun stepsTo(row: Int): Int? = if (isShell) null else shown?.stepsTo(row)

    fun key(row: Int): String? = if (isShell) null else shown?.key(row)

    /** Writes into the line. What that held, such as a message that `/undo` took back, makes place. */
    fun write(words: String) {
        if (!isShell) terminal.write(InputLine.CLEAR)
        // The terminal takes no text for a mistake, and would end the app. Files can come without one.
        val text = words.plain().ifEmpty { return }
        // Key by key, `?` or a tab would do something. But only what is typed after `!` is a command, and an editor in the
        // command line waits for keys.
        val isTyped = if (isShell) '\t' !in text else text.startsWith("!")
        if (isTyped && '\n' !in text) terminal.write(text) else terminal.emulator?.paste(text)
        // Or the Enter key would take a name from the list for the last word, when that begins with `@`.
        if (!isShell && '@' in text.takeLastWhile { !it.isWhitespace() }) terminal.write(" ")
    }

    /** Sends what is in the line, and files, named by where Debian has them. With nothing, it is the Enter key. */
    fun send(files: List<String> = emptyList()) {
        // As when a file is dropped on a terminal. Emptiness puts a picture itself into the message.
        for (file in files) {
            terminal.write(" ")
            terminal.emulator?.paste("'$file'")
        }
        terminal.write("\r")
        if (!isShell) PUSHES_MS.forEach { later.postDelayed(push, it) }
    }

    /**
     * Emptiness reads a thousand letters at once, and those that are left only when more come. The end of a long message
     * would wait there. So it is told again what it knows already.
     */
    private val push = Runnable { if (terminal.isRunning) terminal.write(focus) }
    private val later = Handler(Looper.getMainLooper())

    /**
     * When the window changes its height, parts of the first picture of Emptiness stay behind, in the window and above it.
     * Says whether something was taken away above it.
     */
    fun cleanOpening(): Boolean {
        val emulator = terminal.emulator
        if (isShell || emulator == null || emulator.cursorRow < 2) return false
        val screen = emulator.screen
        val shown = screen.getSelectedText(0, 0, emulator.mColumns, emulator.cursorRow - 2).lines()
        val title = shown.indexOfLast { "Emptiness v" in it }
        // Whatever follows begins in the first column. The rest of an input line may have stayed behind, too.
        val isLast = shown.drop(title + 1).all { it.isBlank() || it.startsWith("  ") || it.startsWith(InputLine.PROMPT) }
        if (title < 0 || !isLast) return false
        // This empties the window, and the picture is drawn anew. After a sign-in that was stopped there is none, and the
        // text would not come back.
        if (shown.take(title).any { row -> row.any(DOTS::contains) }) terminal.write("\u000c")
        val above = -screen.activeTranscriptRows until 0
        val isPicture = !above.isEmpty() && above.all { row ->
            screen.getSelectedText(0, row, emulator.mColumns, row).all { it == ' ' || it in DOTS }
        }
        if (isPicture) screen.clearTranscript()
        return isPicture
    }

    /** Whether a program runs in here. */
    fun holds(program: Program) = terminal.pid > 0 && program.tracer == terminal.pid

    /** What each program here has taken of the processor. */
    fun used(): Map<Int, Long> = (Program.all().filter(::holds) + Program(terminal.pid)).associate { it.id to it.used }

    /** The person wanted it to end. */
    var isEnding = false
        private set

    /** Ends it with everything it started. What was said is kept. */
    fun end() {
        isEnding = true
        // On this signal proot ends all that runs in it. On most others it does nothing.
        if (terminal.isRunning && terminal.pid > 0) runCatching { Os.kill(terminal.pid, OsConstants.SIGQUIT) }
    }

    /**
     * The conversation that is open here. The person can go to another one with `/new` or `/resume`, so it is found by the
     * file that Emptiness keeps locked.
     */
    fun conversation(): String? = if (isShell) null else conversations().firstOrNull()?.also { last = it }

    /** The person can have begun Emptiness in the command line, too. */
    fun conversations(): List<String> =
        Program.all().filter(::holds).flatMap(Program::files).mapNotNull { LOCK.find(it)?.groupValues?.get(1) }

    /** The one that was open here when that was looked up last. After the end nothing else says it. */
    @Volatile var last = was?.id
        private set

    private companion object {
        const val SCROLLBACK = 5_000
        val PUSHES_MS = longArrayOf(50, 150, 400, 1000, 2000)
        val DOTS = '\u2800'..'\u28ff'
        val LOCK = Regex("""/sessions/([^/]+)/\.state/lock$""")
    }
}

/** Without the signs that a terminal takes for keys, such as the one for Enter. Another app can have put them there. */
fun String.plain() = replace("\r\n", "\n").replace('\r', '\n').filter { it == '\n' || it == '\t' || !it.isISOControl() }
