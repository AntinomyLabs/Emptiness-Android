package com.antinomylabs.emptiness

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.widget.LinearLayout
import android.widget.TextView

/** The keys a phone does not have. */
class KeyRow(context: Context, attributes: AttributeSet?) : LinearLayout(context, attributes) {
    /** Gets one of the codes in [KeyEvent]. */
    var onKey: (Int) -> Unit = {}
    var onControl: (Boolean) -> Unit = {}

    /** Whether Ctrl is held for the next key. */
    var control = false
        set(value) {
            field = value
            onControl(value)
            controlKey.setTextColor(context.getColor(if (value) R.color.paper else R.color.ink))
            controlKey.setBackgroundColor(context.getColor(if (value) R.color.ink else android.R.color.transparent))
        }
    private val controlKey: TextView

    init {
        key("ESC", KeyEvent.KEYCODE_ESCAPE)
        key("TAB", KeyEvent.KEYCODE_TAB)
        controlKey = add("CTRL") { control = !control }
        key("/", KeyEvent.KEYCODE_SLASH)
        key("←", KeyEvent.KEYCODE_DPAD_LEFT, repeats = true)
        key("↑", KeyEvent.KEYCODE_DPAD_UP, repeats = true)
        key("↓", KeyEvent.KEYCODE_DPAD_DOWN, repeats = true)
        key("→", KeyEvent.KEYCODE_DPAD_RIGHT, repeats = true)
    }

    private fun key(label: String, code: Int, repeats: Boolean = false) {
        val key = add(label) { onKey(code) }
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

    private fun add(label: String, press: () -> Unit): TextView {
        val key = TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 14f
            setTextColor(context.getColor(R.color.ink))
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                press()
            }
        }
        addView(key, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        return key
    }

    private companion object {
        const val REPEAT_MS = 60L
    }
}
