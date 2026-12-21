package com.antinomylabs.emptiness

import android.os.Process
import android.system.Os
import android.system.OsConstants
import java.io.File

/** What `/proc` says of a program that runs in Debian. Android hides those of other apps there. */
class Program(val id: Int) {
    private fun read(name: String) = runCatching { File("/proc/$id/$name").readText() }.getOrDefault("")

    /** What follows its name, which can hold spaces. */
    private val numbers by lazy { read("stat").substringAfterLast(") ").split(' ').map { it.toLongOrNull() ?: 0 } }
    private val parent get() = numbers.getOrNull(1)?.toInt()
    private val session get() = numbers.getOrNull(3)?.toInt() ?: 0

    /** What it and those it has waited for have taken of the processor, in hundredths of a second. */
    val used get() = numbers.drop(11).take(4).sum()

    /** The proot it runs in, which traces every program. */
    val tracer by lazy { read("status").substringAfter("TracerPid:\t", "").substringBefore('\n').toIntOrNull() ?: 0 }

    /** The files that it has open. */
    fun files(): List<String> =
        File("/proc/$id/fd").listFiles().orEmpty().mapNotNull { runCatching { Os.readlink(it.path) }.getOrNull() }

    companion object {
        fun all(): List<Program> = File("/proc").list().orEmpty().mapNotNull(String::toIntOrNull).map(::Program)

        /**
         * proot ends all that runs in it, but not when the phone has killed it. What is left can do nothing without it, and
         * keeps its conversation from being opened again.
         */
        fun endLeft() {
            val app = Process.myPid()
            all().filter { it.tracer == 0 && it.id != app && it.parent != app && Program(it.session).parent != app }
                .forEach { runCatching { Os.kill(it.id, OsConstants.SIGKILL) } }
        }
    }
}
