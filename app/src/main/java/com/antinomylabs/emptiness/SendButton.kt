package com.antinomylabs.emptiness

import android.content.Context
import android.os.SystemClock
import android.util.AttributeSet
import android.widget.ImageButton

/** Sends what is written. When nothing is, and Emptiness is at work, it stops that. */
class SendButton(context: Context, attributes: AttributeSet) : ImageButton(context, attributes) {
    var onSend: () -> Unit = {}
    var onStop: () -> Unit = {}
    private var pressedAt = 0L
    private val becomeStop = Runnable { isStop = true }
    private var isStop = false
        set(value) {
            if (value == field) return
            field = value
            setImageResource(if (value) R.drawable.stop else R.drawable.up)
            contentDescription = context.getString(if (value) R.string.stop else R.string.send)
        }

    init {
        setOnClickListener {
            pressedAt = SystemClock.uptimeMillis()
            if (isStop) onStop() else onSend()
        }
    }

    fun show(canSend: Boolean, canStop: Boolean) {
        isEnabled = canSend
        alpha = if (canSend) 1f else 0.3f
        removeCallbacks(becomeStop)
        // Or whoever taps twice to send would stop what has just begun.
        val wait = pressedAt + SECOND_TAP_MS - SystemClock.uptimeMillis()
        if (!canStop) isStop = false else postDelayed(becomeStop, wait.coerceAtLeast(0))
    }

    private companion object {
        const val SECOND_TAP_MS = 1_000L
    }
}
