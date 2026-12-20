package com.antinomylabs.emptiness

import android.content.Context
import android.content.res.ColorStateList
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** The keys a phone does not have, written as the terminal writes its labels. */
class KeyRow(context: Context, attributes: AttributeSet?) : LinearLayout(context, attributes) {
    /** Gets one of the codes in [KeyEvent]. */
    var onKey: (Int) -> Unit = {}
    var onControl: (Boolean) -> Unit = {}

    /** Whether Ctrl is held for the next key. */
    var control = false
        set(value) {
            field = value
            onControl(value)
            showControl()
        }
    private val controlKey: TextView
    private val edge = resources.getDimensionPixelSize(R.dimen.edge)

    init {
        key(word("ESC"), KeyEvent.KEYCODE_ESCAPE)
        key(word("TAB"), KeyEvent.KEYCODE_TAB)
        controlKey = add(word("CTRL")) { control = !control }
        key(word("/"), KeyEvent.KEYCODE_SLASH)
        key(arrow(R.drawable.left, R.string.left), KeyEvent.KEYCODE_DPAD_LEFT, repeats = true)
        key(arrow(R.drawable.up, R.string.up), KeyEvent.KEYCODE_DPAD_UP, repeats = true)
        key(arrow(R.drawable.down, R.string.down), KeyEvent.KEYCODE_DPAD_DOWN, repeats = true)
        key(arrow(R.drawable.right, R.string.right), KeyEvent.KEYCODE_DPAD_RIGHT, repeats = true)
        showControl()
        alignEnds(getChildAt(0) as TextView, getChildAt(childCount - 1) as ImageView)
    }

    /** The first one begins, and the last one ends, where the lines of the terminal do. */
    private fun alignEnds(first: TextView, last: ImageView) {
        first.gravity = Gravity.START or Gravity.CENTER_VERTICAL
        first.setPaddingRelative(edge, 0, 0, 0)
        last.scaleType = ImageView.ScaleType.FIT_END
        last.setPaddingRelative(0, last.paddingTop, edge - ARROW_MARGIN.dp, last.paddingBottom)
    }

    private fun showControl() = controlKey.run {
        setTextColor(context.getColor(if (control) R.color.paper else R.color.mute))
        setBackgroundResource(if (control) R.color.ink else R.drawable.press)
        stateDescription = context.getString(if (control) R.string.on else R.string.off)
    }

    private fun key(key: View, code: Int, repeats: Boolean = false) {
        add(key) { onKey(code) }
        if (repeats) key.setOnLongClickListener {
            object : Runnable {
                override fun run() {
                    if (!key.isPressed) return
                    onKey(code)
                    key.postDelayed(this, REPEAT_MS)
                }
            }.run()
            true
        }
    }

    private fun word(label: String) = TextView(context, null, 0, R.style.Text).apply {
        text = label
        gravity = Gravity.CENTER
        maxLines = 1
        setTextColor(context.getColor(R.color.mute))
        val usual = resources.getDimensionPixelSize(R.dimen.text)
        setAutoSizeTextTypeUniformWithConfiguration(usual / 2, usual, 1, TypedValue.COMPLEX_UNIT_PX) // the phone's text can be huge
    }

    private fun arrow(icon: Int, name: Int) = ImageView(context).apply {
        setImageResource(icon)
        contentDescription = context.getString(name)
        imageTintList = ColorStateList.valueOf(context.getColor(R.color.mute))
        scaleType = ImageView.ScaleType.FIT_CENTER
        setPadding(0, ARROW_ABOVE.dp, 0, ARROW_ABOVE.dp)
    }

    private fun <T : View> add(key: T, press: () -> Unit): T {
        key.setBackgroundResource(R.drawable.press)
        key.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            press()
        }
        addView(key, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        return key
    }

    private val Int.dp get() = (this * resources.displayMetrics.density).toInt()

    private companion object {
        const val REPEAT_MS = 60L

        /** Leaves 18 of the 44 dp for an arrow, which is then drawn as thin as the letters are. */
        const val ARROW_ABOVE = 13

        /** What an arrow of this size has free before its tip. */
        const val ARROW_MARGIN = 3
    }
}
