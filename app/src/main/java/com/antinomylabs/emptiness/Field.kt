package com.antinomylabs.emptiness

import android.content.Context
import android.graphics.Canvas
import android.text.TextPaint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.KeyEvent
import android.widget.EditText
import kotlin.math.ceil

/** Where the person writes. It looks like the input line of Emptiness: the same sign, font, size and columns. */
class Field(context: Context, attributes: AttributeSet?) : EditText(context, attributes) {
    private val edge = paddingStart
    private val usual = textSize
    private val sign = TextPaint()

    init {
        useTextSize(usual)
    }

    /**
     * Enter on a keyboard that is connected, where Shift begins a new line. The one on the screen begins a new line by
     * itself, and has the button beside the field.
     */
    var onEnter: () -> Unit = {}

    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        val sends = code == KeyEvent.KEYCODE_ENTER && !event.isShiftPressed && event.device?.isVirtual == false
        if (!sends) return super.onKeyDown(code, event)
        if (event.repeatCount == 0) onEnter()
        return true
    }

    /** As large as the text in the terminal, in pixels, for as long as one can write well with that. */
    fun useTextSize(size: Float) {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size.coerceIn(usual, usual * LARGEST))
        sign.set(paint)
        sign.color = currentTextColor
        setLineSpacing(paint.fontMetrics.leading, 1f) // a field leaves out what a terminal has between its lines
        val indent = ceil(sign.measureText(InputLine.PROMPT)).toInt()
        setPaddingRelative(edge + indent, paddingTop, paddingEnd, paddingBottom)
    }

    /** The sign is before the first line only, and goes out of sight with it. */
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawText(InputLine.PROMPT, edge.toFloat(), baseline.toFloat(), sign)
    }

    private companion object {
        const val LARGEST = 1.5f
    }
}
