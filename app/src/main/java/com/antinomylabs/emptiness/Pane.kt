package com.antinomylabs.emptiness

import android.os.SystemClock
import android.view.View
import com.termux.view.TerminalView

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
        scroll.onAway = { toEnd.visibility = if (it) View.VISIBLE else View.GONE }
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

    /** The lines that can be seen. */
    fun text(): String = terminal.mEmulator?.run {
        screen.getSelectedText(0, terminal.topRow, mColumns, terminal.topRow + mRows - 1).trim()
    }.orEmpty()

    private companion object {
        const val PATIENCE_MS = 100L
        const val PICTURE_MS = 32L
    }
}
