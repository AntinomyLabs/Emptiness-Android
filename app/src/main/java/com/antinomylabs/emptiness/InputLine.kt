package com.antinomylabs.emptiness

import android.graphics.Rect
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.method.PasswordTransformationMethod
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import com.termux.view.TerminalView
import kotlin.math.max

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
    /** The terminal the field writes to. */
    var open: Open? = null
        private set

    /** The one above, whose line is covered, also while the field writes to the command line below it. */
    private var above: Open? = null

    /** What the line has from the field: a command that is being written, so that Emptiness shows those that fit. */
    private var copied = ""

    /** Emptiness is about to complete the command. */
    private var completes = false

    /** A command was sent. Emptiness leaves it in the line when it wants the rest, as the question after `/btw`. */
    private var sent = false

    /** Emptiness asks for a key. */
    var isSecret = false
        private set
    private val usualType = field.inputType

    /** The field has another text. */
    var onWrite: () -> Unit = {}
    val isCommand get() = copied.isNotEmpty()
    var isCovered = false
        private set

    init {
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(text: Editable?) {
                if (!text.isNullOrEmpty()) sent = false
                copy()
                onWrite()
            }
        })
        terminal.viewTreeObserver.addOnPreDrawListener { place(); true }
    }

    fun attach(other: Open, above: Open?) {
        this.above = above
        val old = open
        if (other === old) return
        // A message goes along to another conversation, as the files above it do. For a command line it waits.
        val isText = !isCommand && !isSecret
        if (old != null && (!isText || old.isShell != other.isShell)) {
            old.draft = if (isText) field.text.toString() else ""
            field.text.clear()
        }
        copied = ""
        open = other
        field.setHint(if (other.isShell) R.string.command else R.string.message)
        hide(asksForKey())
        if (field.text.isNotEmpty() && other.draft.isNotEmpty()) field.append("\n")
        field.append(other.draft)
        other.draft = ""
        copy()
    }

    /** Before the screen is built anew: what is being written belongs to its terminal, not to the field. */
    fun keep() {
        if (!isCommand && !isSecret) open?.draft = field.text.toString()
    }

    /** Sends what is in the field, and files, named by where Debian has them. */
    fun send(files: List<String>) {
        val open = open ?: return
        scroll.toEnd()
        val text = field.text.toString().trim()
        // A command is there already, and perhaps the person has chosen another one from the list.
        if (!isCommand && (text.isNotEmpty() || files.isNotEmpty())) open.write(text)
        open.send(files)
        // With a space at its end, it could not be told from what is still there.
        val wasCommand = isCommand && !copied.endsWith(' ')
        copied = ""
        field.text.clear()
        sent = wasCommand
    }

    /** After Tab. What Emptiness makes of the command then has to be in the field too. */
    fun complete() {
        completes = isCommand
    }

    fun onOutput() {
        if (open !== above) return
        hide(asksForKey())
        val line = line() ?: return
        if (line == copied || !line.startsWith("/") || !completes && !(sent && line.endsWith(' '))) return
        completes = false
        copied = line
        field.setText(line)
        field.setSelection(line.length)
    }

    private fun copy() {
        val session = open?.takeIf { !it.isShell }?.terminal ?: return
        // Chinese keyboards have a wide one.
        val text = field.text.toString().let { if (it.startsWith("／")) "/" + it.drop(1) else it }
        val wanted = if (text.startsWith("/") && text.none(Char::isISOControl)) text else ""
        if (wanted == copied) return
        scroll.toEnd() // where Emptiness shows those that fit
        when {
            isCommand && wanted.startsWith(copied) -> session.write(wanted.removePrefix(copied))
            // Emptiness counts whole signs, and some are made of several letters.
            copied.startsWith(wanted) && copied.drop(wanted.length).all { it.code < 0x80 } ->
                session.write("\u007f".repeat(copied.length - wanted.length))
            else -> session.write(CLEAR + wanted)
        }
        copied = wanted
    }

    private fun asksForKey() = open === above && text()?.startsWith(KEY) == true

    /** Shows points in the place of a key, and tells the keyboard that this is nothing to learn from. */
    private fun hide(secret: Boolean) {
        if (secret == isSecret) return
        // Or a key that was not sent would be there to read, as a message.
        if (isSecret) field.text.clear()
        isSecret = secret
        field.transformationMethod = if (secret) PasswordTransformationMethod.getInstance() else null
        field.setRawInputType(if (secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD else usualType)
        field.setHint(if (secret) R.string.key else R.string.message)
        field.context.getSystemService(InputMethodManager::class.java).restartInput(field)
    }

    /** The row with the cursor, if that is the line. */
    private fun text(): String? {
        val emulator = above?.takeIf { !it.isShell }?.terminal?.emulator ?: return null
        val row = emulator.screen.getSelectedText(0, emulator.cursorRow, emulator.mColumns, emulator.cursorRow)
        return if (row.startsWith(PROMPT)) row.removePrefix(PROMPT) else null
    }

    /** What is in the line, up to the cursor. Empty when Emptiness only says there what could be. */
    private fun line(): String? {
        val text = text() ?: return null
        if (EMPTY.any(text::startsWith)) return ""
        val width = above!!.terminal.emulator.cursorCol - PROMPT.length
        return text.take(text.letterAt(width)) + " ".repeat(max(0, width - text.columns))
    }

    private fun rowBelowQuestion(): Int? {
        val emulator = above?.takeIf { it.asks }?.terminal?.emulator ?: return null
        return (emulator.cursorRow + 1 until emulator.mRows).find { row ->
            val text = emulator.screen.getSelectedText(0, row, emulator.mColumns, row)
            EMPTY.any { text.startsWith(PROMPT + it) }
        }
    }

    /** Before every picture, because the line moves with whatever is above it. */
    private fun place() {
        if (above?.isDrawing == true || terminal.mEmulator == null) return
        val line = line()
        val copied = if (open === above) copied else ""
        isCovered = line != null && (line.isEmpty() && copied.isEmpty() || line == copied)
        // While Emptiness asks something, the cursor is at the answers, and the line below them can not be written in.
        val row = if (isCovered) terminal.mEmulator.cursorRow else rowBelowQuestion()
        cover.visibility = if (row != null) View.VISIBLE else View.INVISIBLE
        if (row == null) return
        cover.translationY = scroll.above + (row - terminal.topRow) * scroll.line + terminal.translationY
        cover.clipBounds = Rect(0, 0, cover.width, scroll.line)
    }

    companion object {
        /**
         * Removes 300 lines from the end: what is before the cursor, then the line break. Escape would stop the work. Many
         * more would not be read at once, see `Open.push`.
         */
        val CLEAR = "\u0005" + "\u0015\u007f".repeat(300)
        const val PROMPT = "› "
        private const val KEY = "Paste it here"
        private val EMPTY = listOf("Describe a task", "Add a message", KEY)
    }
}
