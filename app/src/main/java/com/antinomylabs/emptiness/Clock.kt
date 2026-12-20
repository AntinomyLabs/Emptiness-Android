package com.antinomylabs.emptiness

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Notices when the phone has stopped the app. Many do that soon after the person has left it, each by rules of its maker,
 * and none says so. But this clock then stands still as well.
 */
class Clock {
    private val handler = Handler(Looper.getMainLooper())
    private var last = SystemClock.elapsedRealtime()
    private var stopped = 0L

    /** It only counts while something is done. Otherwise the phone may well sleep. */
    var runs = false
        set(value) {
            if (field == value) return
            look()
            field = value
            handler.removeCallbacksAndMessages(null)
            if (value) tick()
        }

    private fun tick() {
        look()
        handler.postDelayed(::tick, TICK_MS)
    }

    private fun look() {
        val now = SystemClock.elapsedRealtime()
        val late = now - last - TICK_MS
        if (runs && late > LATE_MS) stopped += late
        last = now
    }

    /** For how long the app stood still, in seconds. After that it counts from zero. */
    fun takeStopped(): Long {
        look()
        return (stopped / 1000).also { stopped = 0 }
    }

    private companion object {
        const val TICK_MS = 1000L
        const val LATE_MS = 3000L
    }
}
