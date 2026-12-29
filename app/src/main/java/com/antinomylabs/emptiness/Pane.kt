package com.antinomylabs.emptiness

import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import com.termux.view.TerminalView
import java.io.File
import kotlin.math.abs

/** A place for a terminal on the screen, with its own scrolling. */
class Pane(val view: View, private val onShown: () -> Unit = {}) {
    val scroll: ScrollArea = view.findViewById(R.id.scroll)
    val terminal: TerminalView = view.findViewById(R.id.terminal)

    var open: Open? = null
        private set

    /** Shows a picture that does not become whole, as from an editor that hides the cursor. */
    private val showOutput = Runnable { showOutput() }
    private var waits = false
    private var shownAt = 0L

    init {
        val toEnd = view.findViewById<View>(R.id.to_end)
        toEnd.setOnClickListener { scroll.returnToEnd() }
        val toMessage = view.findViewById<View>(R.id.to_message)
        toMessage.setOnClickListener { open?.messageBefore(terminal.topRow)?.let(scroll::goTo) }
        scroll.onAway = {
            toEnd.visibility = if (it) View.VISIBLE else View.GONE
            toMessage.visibility = if (it && open?.isShell == false) View.VISIBLE else View.GONE
        }
    }

    fun show(open: Open) {
        this.open = open
        terminal.attachSession(open.terminal)
        scroll.toEnd()
    }

    /** It goes on, but not here. */
    fun leave() {
        open = null
    }

    /**
     * A picture arrives in several pieces. It is shown when it is whole, or the cursor would flicker. An answer brings up to
     * 60 a second. Every other one is left out, which nobody sees, and which halves the work.
     */
    fun onOutput() {
        scroll.keepInside()
        val isWhole = open?.isDrawing != true
        val wait = if (isWhole) shownAt + PICTURE_MS - SystemClock.uptimeMillis() else PATIENCE_MS
        when {
            isWhole && wait <= 0 -> showOutput()
            isWhole || !waits -> {
                waits = !isWhole
                terminal.removeCallbacks(showOutput)
                terminal.postDelayed(showOutput, wait)
            }
        }
    }

    private fun showOutput() {
        waits = false
        shownAt = SystemClock.uptimeMillis()
        terminal.removeCallbacks(showOutput)
        scroll.onOutput()
        onShown()
    }

    var onLink: (String) -> Unit = {}

    /** The name of a picture of the conversation, as in `[Image 2]`. */
    var onPicture: (String) -> Unit = {}

    /** Which of these paths, written in a terminal, is a file that can be given to other apps. */
    var findFile: (Open, List<String>) -> File? = { _, _ -> null }

    /** A file was tapped there, in the window. */
    var onFile: (File, Rect) -> Unit = { _, _ -> }

    /** The chosen entry of a list is wanted. */
    var onEnter: () -> Unit = {}

    /**
     * A tap in a list goes to that entry, and one on the chosen entry takes it. One on a row that names a key for what it
     * offers presses that. A tap on an address opens the page, and one on a picture shows it whole. One on the path of a
     * file offers to open it in another app.
     */
    fun take(tap: MotionEvent): Boolean {
        val (column, row) = terminal.getColumnAndRow(tap, true)
        val steps = open?.stepsTo(row)
        val key = if (steps == null) open?.key(row) else null
        if (key != null) return true.also { open?.terminal?.write(key) }
        val link = if (steps == null) open?.link(column, row) else null
        val picture = if (steps == null && link == null) open?.picture(column, row) else null
        val file = if (steps == null && link == null && picture == null) open?.let { findFile(it, it.paths(column, row)) } else null
        when {
            link != null -> onLink(link)
            picture != null -> onPicture(picture)
            file != null -> onFile(file, place(tap))
            steps == null -> return false
            steps == 0 -> onEnter()
            else -> repeat(abs(steps)) {
                terminal.handleKeyCode(if (steps > 0) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP, 0)
            }
        }
        return true
    }

    /** Where a finger was, as wide as it is. */
    private fun place(tap: MotionEvent): Rect {
        val (left, top) = IntArray(2).also(terminal::getLocationInWindow)
        val x = left + tap.x.toInt()
        val y = top + tap.y.toInt()
        val reach = (FINGER_DP * terminal.resources.displayMetrics.density).toInt()
        return Rect(x, y - reach, x, y + reach)
    }

    /** The lines that can be seen. */
    fun text(): String = terminal.mEmulator?.run {
        screen.getSelectedText(0, terminal.topRow, mColumns, terminal.topRow + mRows - 1).trim()
    }.orEmpty()

    private companion object {
        const val PATIENCE_MS = 100L
        const val PICTURE_MS = 32L
        const val FINGER_DP = 16
    }
}
