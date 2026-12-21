package com.antinomylabs.emptiness

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.EdgeEffect
import android.widget.FrameLayout
import android.widget.OverScroller
import com.termux.terminal.TerminalBuffer
import com.termux.terminal.TerminalEmulator
import com.termux.view.TerminalRenderer
import com.termux.view.TerminalView
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A space that the terminal does not count as one. */
private const val HELD = '\u00a0'

/**
 * Lets the terminal follow the finger by pixels, and glide on like every list of the phone. By itself the terminal moves
 * by whole lines, glides many times faster than the finger was, and goes back to the end with every output.
 */
class ScrollArea(context: Context, attributes: AttributeSet) : FrameLayout(context, attributes) {
    private val terminal by lazy { findViewById<TerminalView>(R.id.terminal) }
    private val limits = ViewConfiguration.get(context)

    /** From the top of the terminal to its first line, and from one line to the next. */
    var above = 0
        private set
    var line = 1
        private set

    /** How far the lines are moved down. The part that is free above them belongs to `peek`, if there is a line before. */
    private var shift = 0

    /** In pixels from the end of the screen. */
    private val position get() = -terminal.topRow * line + shift

    /**
     * Rows at the end of the screen that hold nothing, as when a list below the input line was closed. They stay out of
     * sight, so that the text always ends right above the keys, and more of what was before is there to read.
     */
    private var free = 0

    /** Where the text ends. */
    private val end get() = free * line

    /** Whether new output is out of sight, because the person reads what was before. */
    private var isAway = false
    var onAway: (Boolean) -> Unit = {}

    /** It is on its way to the end, wherever that moves meanwhile. */
    private var returns = false

    /** The line before the first one. The terminal draws only whole ones. */
    private val peek = object : View(context) {
        override fun onDraw(canvas: Canvas) {
            val emulator = terminal.mEmulator ?: return
            if (emulator.screen.activeTranscriptRows <= -terminal.topRow) return
            // It would draw a whole screen, and all but one line of that is hidden.
            val rows = emulator.mRows
            emulator.mRows = 1
            terminal.mRenderer.render(emulator, canvas, terminal.topRow - 1, -1, -1, -1, -1)
            emulator.mRows = rows
        }
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        addView(peek, indexOfChild(terminal) + 1)
        setWillNotDraw(false) // for the edges
    }

    /**
     * Only in even sizes. With those, a letter is a whole number of pixels wide, and a Chinese one exactly two of them.
     * With any other, the terminal stretches each Chinese one to fit, and draws it by itself.
     */
    fun useFont(font: Typeface, size: Int) {
        val even = (size / 2f).roundToInt() * 2
        val paint = Paint().apply { typeface = font; textSize = even.toFloat() }
        keepPlace {
            terminal.mRenderer = TerminalRenderer(even, font).also(TerminalPaint::giveTo)
            terminal.updateSize()
            terminal.invalidate()
            line = ceil(paint.fontSpacing).toInt()
            above = line + ceil(paint.ascent()).toInt()
        }
        peek.clipBounds = Rect(0, above, Int.MAX_VALUE, above + line)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) =
        keepPlace { super.onLayout(changed, left, top, right, bottom) }

    /** With another size, as when the keyboard opens, the terminal goes to the end. */
    private fun keepPlace(change: () -> Unit) {
        val lines = (position - end) / line.toFloat()
        holdRows(change)
        free = countFree()
        moveTo(end + (lines * line).roundToInt())
        // What is less than a row would be free below the last one. The terminal has four rows at least.
        val room = height - above
        translationY = if (room < 4 * line) 0f else (room % line).toFloat()
    }

    /**
     * When the window becomes lower, the terminal drops one row from its end for each empty one below the cursor, also when
     * there is text below that. So those hold something meanwhile that is not seen.
     */
    private fun holdRows(change: () -> Unit) {
        val emulator = terminal.mEmulator?.takeIf { !it.hasWindow() } ?: return change()
        fun replace(old: Char, new: Char) {
            val below = emulator.cursorRow + 1 until emulator.mRows - countFree()
            for (row in below) if (emulator.screen.isBlank(row, old)) emulator.screen.run { setChar(0, row, new.code, getStyleAt(row, 0)) }
        }
        replace(' ', HELD)
        change()
        replace(HELD, ' ')
    }

    private fun countFree(): Int {
        val emulator = terminal.mEmulator?.takeIf { !it.hasWindow() } ?: return 0
        val below = emulator.mRows - 1 downTo emulator.cursorRow + 1
        return below.takeWhile { row -> emulator.screen.isBlank(row) }.size
    }

    /** With `first` in the first column, and nothing after that. */
    private fun TerminalBuffer.isBlank(row: Int, first: Char = ' '): Boolean {
        val line = allocateFullLineIfNecessary(externalToInternalRow(row))
        return line.mText[0] == first && (1 until line.spaceUsed).all { line.mText[it] == ' ' }
    }

    /** A program can remove what was before its window. The terminal cannot draw lines that are no longer there. */
    fun keepInside() {
        val before = terminal.mEmulator?.screen?.activeTranscriptRows ?: return
        if (-terminal.topRow > before) terminal.topRow = -before
    }

    /** New output is followed only at the end. Elsewhere, what the person reads stays where it is. */
    fun onOutput() {
        val reads = position >= end + line || position > end && (drags || !scroller.isFinished)
        val place = position + if (returns) 0 else line * (terminal.mEmulator?.scrollCounter ?: 0)
        if (!terminal.isSelectingText) terminal.topRow = 0 // or it would show its scroll bar
        terminal.onScreenUpdated()
        free = countFree()
        if (reads) moveTo(place) else if (!terminal.isSelectingText) moveTo(end)
        peek.invalidate()
    }

    fun toEnd() {
        returns = false
        scroller.abortAnimation()
        free = countFree()
        moveTo(end)
    }

    /** Returns how much of it was beyond the first or the last line. */
    private fun moveTo(wanted: Int): Int {
        val before = terminal.mEmulator?.screen?.activeTranscriptRows ?: 0
        val most = max(line * before, end)
        val place = wanted.coerceIn(end, most)
        val row = -min(place / line, before)
        if (row != terminal.topRow || terminal.isSelectingText) {
            terminal.topRow = row
            terminal.invalidate()
            peek.invalidate()
        }
        shift = place + row * line
        terminal.translationY = shift.toFloat()
        peek.translationY = (shift - line).toFloat()
        peek.visibility = if (shift > 0 && -row < before) VISIBLE else INVISIBLE
        if (isAway != place >= end + line) {
            isAway = !isAway
            onAway(isAway)
        }
        return if (most > end) wanted - place else 0
    }

    private fun moveBy(pixels: Int): Int {
        val emulator = terminal.mEmulator ?: return 0
        if (emulator.hasWindow()) return pass(pixels, emulator).let { 0 }
        // Lines that came since the last picture would make it jump.
        if (emulator.scrollCounter > 0) onOutput()
        return moveTo(position + pixels)
    }

    /** A program such as an editor has the whole window, and does the scrolling itself. */
    private fun TerminalEmulator.hasWindow() = isAlternateBufferActive || isMouseTrackingActive

    /** What has moved, but not yet by a line, for such a program. */
    private var rest = 0

    /** Tells the program what a mouse wheel would, or else the arrow keys. */
    private fun pass(pixels: Int, emulator: TerminalEmulator) {
        rest += pixels
        val up = rest > 0
        repeat(abs(rest) / line) {
            if (emulator.isMouseTrackingActive) {
                val wheel = if (up) TerminalEmulator.MOUSE_WHEELUP_BUTTON else TerminalEmulator.MOUSE_WHEELDOWN_BUTTON
                emulator.sendMouseEvent(wheel, touched[0] + 1, touched[1] + 1, true)
            } else {
                terminal.handleKeyCode(if (up) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN, 0)
            }
        }
        rest %= line
    }

    // The finger

    /** Above a short text there is nothing of the terminal that could feel it. */
    private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onSingleTapUp(event: MotionEvent) = true.also { onTap() }
    })
    var onTap: () -> Unit = {}
    private var drags = false
    private var startX = 0f
    private var lastY = 0f

    /** The column and the row of the finger. */
    private var touched = intArrayOf(0, 0)

    /** The gesture belongs to the terminal: two fingers for the size, or a long press to select. */
    private var isOther = false
    private var selected = false

    /** Another finger leads now, at another place. */
    private var changesFinger = false
    private val speed = VelocityTracker.obtain()

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) speed.clear()
        speed.addMovement(event)
        return super.dispatchTouchEvent(event)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.x
                lastY = event.y
                rest = 0
                touched = terminal.mEmulator?.let { terminal.getColumnAndRow(event, false) } ?: touched
                isOther = event.isFromSource(InputDevice.SOURCE_MOUSE)
                selected = terminal.isSelectingText
                // A touch stops it, and does nothing else.
                drags = !scroller.isFinished
                returns = false
                scroller.abortAnimation()
            }
            MotionEvent.ACTION_POINTER_DOWN -> isOther = true
            MotionEvent.ACTION_MOVE -> {
                if (terminal.isSelectingText && !selected) isOther = true
                if (!isOther && hypot(event.x - startX, event.y - lastY) > limits.scaledTouchSlop) {
                    drags = true
                    lastY = event.y
                }
            }
        }
        return drags
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (terminal.isSelectingText) terminal.updateFloatingToolbarVisibility(event)
        if (!drags) taps.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> changesFinger = true
            MotionEvent.ACTION_MOVE -> {
                if (changesFinger) lastY = event.y
                changesFinger = false
                val pixels = (event.y - lastY).toInt()
                lastY += pixels
                drag(pixels)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                drags = false
                edges.forEach(EdgeEffect::onRelease)
                speed.computeCurrentVelocity(1000, limits.scaledMaximumFlingVelocity.toFloat())
                val fast = abs(speed.yVelocity) > limits.scaledMinimumFlingVelocity
                if (fast && event.actionMasked == MotionEvent.ACTION_UP) glide(speed.yVelocity.toInt()) else settle()
            }
        }
        return true
    }

    private fun drag(pixels: Int) {
        val beyond = moveBy(pixels)
        if (beyond == 0) return edges.forEach(EdgeEffect::onRelease)
        edge(beyond).onPull(abs(beyond) / height.toFloat())
        postInvalidateOnAnimation()
    }

    // After the finger

    private val scroller = OverScroller(context)

    /** Where the scroller was. Only its steps count, because new output can move everything meanwhile. */
    private var seen = 0

    private val step = object : Runnable {
        override fun run() {
            if (!scroller.computeScrollOffset()) {
                returns = false
                return settle()
            }
            val beyond = moveBy(scroller.currY - seen)
            seen = scroller.currY
            if (beyond == 0) return postOnAnimation(this)
            edge(beyond).onAbsorb(scroller.currVelocity.toInt())
            scroller.abortAnimation()
            postInvalidateOnAnimation()
        }
    }

    private fun glide(speed: Int) {
        scroller.fling(0, 0, 0, speed, 0, 0, Int.MIN_VALUE, Int.MAX_VALUE)
        begin()
    }

    /** So near to the end, the person wants to be there, and to see what comes. */
    private fun settle() {
        if (!drags && position - end in 1 until line) returnToEnd()
    }

    fun returnToEnd() {
        returns = true
        glideTo(end)
    }

    /** Brings a row to the top. */
    fun goTo(row: Int) {
        returns = false
        glideTo(max(-row * line, end))
    }

    /** From far away it shows only the last part of the way. */
    private fun glideTo(place: Int) {
        scroller.abortAnimation()
        moveTo(position.coerceIn(place - height, place + height))
        scroller.startScroll(0, 0, 0, place - position)
        begin()
    }

    private fun begin() {
        seen = 0
        removeCallbacks(step)
        postOnAnimation(step)
    }

    /** A wheel, or two fingers on a touchpad. */
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_SCROLL) return super.dispatchGenericMotionEvent(event)
        touched = terminal.mEmulator?.let { terminal.getColumnAndRow(event, false) } ?: touched
        moveBy((event.getAxisValue(MotionEvent.AXIS_VSCROLL) * limits.scaledVerticalScrollFactor).toInt())
        return true
    }

    // The edges give way a little, as everywhere on the phone

    private val edges = List(2) { EdgeEffect(context) }

    private fun edge(beyond: Int) = edges[if (beyond > 0) 0 else 1]

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        edges.forEach { it.setSize(width, height) }
    }

    override fun draw(canvas: Canvas) {
        super.draw(canvas)
        edges.forEachIndexed { i, edge ->
            if (edge.isFinished) return@forEachIndexed
            canvas.save()
            canvas.rotate(180f * i, width / 2f, height / 2f)
            if (edge.draw(canvas)) postInvalidateOnAnimation()
            canvas.restore()
        }
    }
}
