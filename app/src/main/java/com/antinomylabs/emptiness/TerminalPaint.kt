package com.antinomylabs.emptiness

import android.graphics.Paint
import android.graphics.Typeface
import com.termux.view.TerminalRenderer

/** Draws the letters of the terminal in place of its own paint, which makes bold ones badly and measures each one anew. */
class TerminalPaint private constructor(private val plain: Paint) : Paint(plain) {
    private val bold = Typeface.create(plain.typeface, 700, false)
    private val widths = FloatArray(Char.MAX_VALUE.code + 1)

    /**
     * The terminal says this before every piece of text, and would thicken all lines of the letters. This takes those that
     * were drawn bold. They are as wide as the others, so everything stays where it is.
     */
    override fun setFakeBoldText(isBold: Boolean) {
        typeface = if (isBold) bold else plain.typeface
    }

    /**
     * With every picture, the terminal asks for the width of each letter that is not ASCII: a thousand times for a screen of
     * Chinese, which it then draws with 40 calls, one for a line.
     */
    override fun measureText(text: CharArray, index: Int, count: Int): Float {
        if (count != 1) return plain.measureText(text, index, count) // two make one sign, as with emoji
        val letter = text[index].code
        if (widths[letter] == 0f) widths[letter] = plain.measureText(text, index, 1)
        return widths[letter]
    }

    companion object {
        /** The terminal has no other way to change how it draws. A shrunk app has other names for fields. */
        fun giveTo(renderer: TerminalRenderer) {
            val paint = TerminalRenderer::class.java.declaredFields.first { it.type == Paint::class.java }
            paint.isAccessible = true
            paint.set(renderer, TerminalPaint(paint.get(renderer) as Paint))
        }
    }
}
