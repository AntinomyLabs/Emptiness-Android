package com.antinomylabs.emptiness

import android.graphics.Rect
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import com.termux.view.TerminalView

/**
 * Emptiness has an input line in the terminal, and the phone has a field below it. The person writes in the field, where
 * every keyboard works. The line is covered for as long as it holds nothing that is not in the field as well.
 */
class InputLine(
    private val scroll: ScrollArea,
    private val terminal: TerminalView,
    private val cover: View,
    private val field: EditText,
) {
    /** The terminal that is shown. */
    var open: Open? = null
        private set

    /** What the line has from the field: a command that is being written, so that Emptiness shows those that fit. */
    private var copied = ""

    /** Emptiness is about to complete the command. */
    private var completes = false

    val isCommand get() = copied.isNotEmpty()
    val isCovered get() = cover.visibility == View.VISIBLE

    init {
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(text: Editable?) = copy()
        })
        terminal.viewTreeObserver.addOnPreDrawListener { place(); true }
    }

    fun attach(other: Open) {
        if (other === open) return
        // What was begun belongs to the terminal it was for.
        if (open != null) field.text.clear()
        copied = ""
        open = other
        copy()
    }

    /** Sends what is in the field, and pictures, named by where Debian has them. Without anything, it is the Enter key. */
    fun send(pictures: List<String>) {
        val session = open?.terminal ?: return
        scroll.toEnd()
        val text = field.text.toString().trim()
        when {
            // It is there already, and perhaps the person has chosen another one from the list.
            isCommand -> {}
            '\n' in text -> replace(text) { session.emulator?.paste(it) }
            text.isNotEmpty() || pictures.isNotEmpty() -> replace(text, session::write)
        }
        // As when a file is dropped on a terminal. Emptiness puts the picture itself into the message.
        for (picture in pictures) {
            session.write(" ")
            session.emulator?.paste("'$picture'")
        }
        session.write("\r")
        copied = ""
        field.text.clear()
    }

    /** What the line held, such as a message that `/undo` took back, makes place for the new one. */
    private fun replace(text: String, write: (String) -> Unit) {
        if (open?.isShell == false) open?.terminal?.write(CLEAR)
        write(text)
    }

    /** After Tab. What Emptiness makes of the command then has to be in the field too. */
    fun complete() {
        completes = isCommand
    }

    fun onOutput() {
        val line = line() ?: return
        if (!completes || line == copied || !line.startsWith("/")) return
        completes = false
        copied = line
        field.setText(line)
        field.setSelection(line.length)
    }

    private fun copy() {
        val session = open?.takeIf { !it.isShell }?.terminal ?: return
        // Chinese keyboards have a wide one.
        val text = field.text.toString().let { if (it.startsWith("／")) "/" + it.drop(1) else it }
        val wanted = if (text.startsWith("/") && '\n' !in text) text else ""
        if (wanted == copied) return
        scroll.toEnd() // where Emptiness shows those that fit
        when {
            isCommand && wanted.startsWith(copied) -> session.write(wanted.removePrefix(copied))
            copied.startsWith(wanted) -> session.write("\u007f".repeat(copied.length - wanted.length))
            else -> session.write(CLEAR + wanted)
        }
        copied = wanted
    }

    /** What is in the line, up to the cursor. Empty when Emptiness only says there what could be. */
    private fun line(): String? {
        val emulator = open?.takeIf { !it.isShell }?.terminal?.emulator ?: return null
        val row = emulator.screen.getSelectedText(0, emulator.cursorRow, emulator.mColumns, emulator.cursorRow)
        if (!row.startsWith(PROMPT)) return null
        val text = row.removePrefix(PROMPT)
        if (EMPTY.any(text::startsWith)) return ""
        val length = emulator.cursorCol - PROMPT.length
        return text.padEnd(length).take(length)
    }

    /** Before every picture, because the line moves with whatever is above it. */
    private fun place() {
        if (open?.isDrawing == true) return
        val line = line()
        val covers = line != null && (line.isEmpty() && copied.isEmpty() || line == copied)
        cover.visibility = if (covers) View.VISIBLE else View.INVISIBLE
        if (!covers) return
        val row = terminal.mEmulator.cursorRow - terminal.topRow
        cover.translationY = scroll.above + row * scroll.line + terminal.translationY
        cover.clipBounds = Rect(0, 0, cover.width, scroll.line)
    }

    companion object {
        /** Removes 30 lines from the end: what is before the cursor, then the line break. Escape would stop the work. */
        val CLEAR = "\u0005" + "\u0015\u007f".repeat(30)
        const val PROMPT = "› "
        private val EMPTY = listOf("Describe a task", "Add a message")
    }
}
