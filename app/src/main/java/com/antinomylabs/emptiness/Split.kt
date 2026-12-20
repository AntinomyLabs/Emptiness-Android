package com.antinomylabs.emptiness

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.LinearLayout
import kotlin.math.abs

/** Two views, one above the other, with a bar between them that can be dragged. The lower one can be closed, or have it all. */
class Split(context: Context, attributes: AttributeSet) : LinearLayout(context, attributes) {
    private val upper by lazy { getChildAt(0) }
    private val bar by lazy { getChildAt(1) }
    private val lower by lazy { getChildAt(2) }
    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    /** How much of the height the lower one has: from nothing, 0, to all of it, 1. */
    var share = 0f
        set(value) {
            if (value > 0 && value < 1) usual = value
            if (value == field) return
            field = value
            place()
            onShare()
        }

    /** The one the person writes to. Where there is little room, as above a keyboard, only that one is shown. */
    var isLowerActive = false
        set(value) {
            field = value
            place()
        }
    private var isTight = false

    /** What it had when both could be seen. */
    var usual = 0.45f
        private set
    var onShare: () -> Unit = {}

    val isOpen get() = share > 0
    val isWhole get() = share == 1f
    val showsUpper get() = upper.visibility == View.VISIBLE
    val showsLower get() = lower.visibility == View.VISIBLE

    private fun place() {
        val part = if (isTight && isOpen && !isWhole) (if (isLowerActive) 1f else 0f) else share
        give(upper, 1 - part)
        give(lower, part)
        bar.visibility = if (isOpen) View.VISIBLE else View.GONE
    }

    private fun give(view: View, part: Float) {
        val visible = if (part > 0) View.VISIBLE else View.GONE
        val params = view.layoutParams as LayoutParams
        if (view.visibility == visible && params.weight == part) return
        if (visible == View.GONE && view.hasFocus()) {
            // Or the first button of the screen would get the focus.
            val other = if (view === upper) lower else upper
            other.visibility = View.VISIBLE
            other.requestFocus()
        }
        view.visibility = visible
        view.layoutParams = params.apply { weight = part }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val isTight = MeasureSpec.getSize(heightMeasureSpec) < ROOM_FOR_BOTH * density
        if (isTight != this.isTight) {
            this.isTight = isTight
            place()
            post(onShare)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        // Over the two, while it is dragged.
        bar.translationZ = 1f
        bar.outlineProvider = null
    }

    private var start = 0f
    private var holds = false
    private var drags = false

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        follow(event)
        return drags
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_DOWN) follow(event)
        return holds
    }

    /** Only the bar moves with the finger. The terminals get their new size at the end, because programs draw all anew then. */
    private fun follow(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                start = event.y
                holds = showsUpper && showsLower && event.y.toInt() in bar.top until bar.bottom
                drags = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (holds && abs(event.y - start) > slop) drags = true
                if (drags) bar.translationY = (event.y - start).coerceIn(-bar.top.toFloat(), (height - bar.bottom).toFloat())
            }
            MotionEvent.ACTION_UP -> if (drags) settle()
            MotionEvent.ACTION_CANCEL -> bar.translationY = 0f
        }
    }

    private fun settle() {
        val above = bar.top + bar.translationY
        val below = height - bar.height - above
        bar.translationY = 0f
        drags = false
        share = when {
            above < LEAST_ABOVE * density -> 1f
            below < LEAST_BELOW * density -> 0f
            else -> below / (above + below)
        }
    }

    private companion object {
        /** In dp. With less, nothing could be read in it. */
        const val LEAST_ABOVE = 96
        const val LEAST_BELOW = 64
        const val ROOM_FOR_BOTH = 400
    }
}
