package com.antinomylabs.emptiness

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import kotlin.concurrent.thread

/**
 * Keeps the phone from sleeping while something is done. Emptiness says when it is at work. A build in the command line
 * does not, nor does a command that goes on after an answer: those are known by what they take of the processor.
 */
class Awake(context: Context, private val terminals: () -> List<Open>) {
    private val lock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "emptiness:work").apply { setReferenceCounted(false) }
    private val handler = Handler(Looper.getMainLooper())

    private val works get() = terminals().any { it.works }

    /** Emptiness has begun or ended something. After that there is time to tell the person. */
    fun onWork() = lock.acquire(if (works) LONGEST_MS else A_WHILE_MS)

    fun end() {
        isAlone = false
        lock.release()
    }

    /** Nobody looks at the app. While somebody does, the screen is on, and the phone stays awake by itself. */
    var isAlone = false
        set(value) {
            field = value
            round++
            if (value) check(emptyMap(), round, SystemClock.elapsedRealtime() + LONGEST_MS)
        }

    /** Each time the person leaves the app, another one begins. */
    private var round = 0

    /** Compares what the programs have used of the processor with what it was `before`. */
    private fun check(before: Map<Int, Long>, mine: Int, until: Long) {
        val open = terminals().toList()
        if (mine != round || open.isEmpty() || SystemClock.elapsedRealtime() > until) return
        thread {
            val used = open.fold(emptyMap<Int, Long>()) { all, one -> all + one.used() }
            handler.post {
                if (mine != round) return@post
                val isBusy = used.any { (program, ticks) -> ticks - (before[program] ?: 0) > BUSY_TICKS }
                if (isBusy && !works) lock.acquire(A_WHILE_MS)
                handler.postDelayed({ check(used, mine, until) }, CHECK_MS)
            }
        }
    }

    private companion object {
        const val LONGEST_MS = 3 * 60 * 60 * 1000L
        const val A_WHILE_MS = 30_000L
        const val CHECK_MS = 20_000L

        /** Hundredths of a second: more than what a server takes that waits for somebody. */
        const val BUSY_TICKS = 40
    }
}
