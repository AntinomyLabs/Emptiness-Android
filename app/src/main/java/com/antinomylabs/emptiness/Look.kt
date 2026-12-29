package com.antinomylabs.emptiness

import android.content.Context
import android.content.res.Configuration
import com.termux.terminal.TerminalColors
import com.termux.terminal.TextStyle

/** Light or dark: as the phone is, or as the person wants it here. */
enum class Look(val title: Int, private val night: Int?) {
    PHONE(R.string.look_phone, null),
    LIGHT(R.string.look_light, Configuration.UI_MODE_NIGHT_NO),
    DARK(R.string.look_dark, Configuration.UI_MODE_NIGHT_YES);

    /** What is different here from the rest of the phone. */
    fun configuration() = night?.let { Configuration().apply { uiMode = it } }

    companion object {
        private const val NAME = "look"

        private fun settings(context: Context) = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

        fun chosen(context: Context): Look =
            settings(context).getString(NAME, null).let { name -> entries.find { it.name == name } } ?: PHONE

        fun choose(context: Context, look: Look) = settings(context).edit().putString(NAME, look.name).apply()

        /**
         * Programs ask only once whether it is dark. So Emptiness is told that it always is, and that there are only 256
         * colours, which it then names by their numbers. What a number looks like is decided here: with the look, all that
         * is on the screen already changes too.
         */
        fun useColors(context: Context, terminals: List<Open>) {
            val colors = TerminalColors.COLOR_SCHEME.mDefaultColors
            val (paper, ink) = context.getColor(R.color.paper) to context.getColor(R.color.ink)
            for (i in GREYS) colors[i] = mix(paper, ink, (i - GREYS.first) / (GREYS.last - GREYS.first).toFloat())
            context.resources.getIntArray(R.array.basic).copyInto(colors)
            for ((i, color) in NAMED) colors[i] = context.getColor(color)
            colors[TextStyle.COLOR_INDEX_FOREGROUND] = ink
            colors[TextStyle.COLOR_INDEX_BACKGROUND] = paper
            colors[TextStyle.COLOR_INDEX_CURSOR] = ink
            terminals.forEach { it.terminal.emulator?.mColors?.reset() }
        }

        private fun mix(from: Int, to: Int, part: Float): Int {
            val channel = { shift: Int ->
                val (a, b) = (from shr shift and 0xff) to (to shr shift and 0xff)
                (a + (b - a) * part).toInt() shl shift
            }
            return (0xff shl 24) or channel(16) or channel(8) or channel(0)
        }

        private val GREYS = 232..255

        /** The numbers that the dark theme in crates/tui/src/theme.rs has for its colours. */
        private val NAMED = mapOf(
            255 to R.color.ink,
            250 to R.color.mute,
            246 to R.color.dim,
            237 to R.color.rule,
            235 to R.color.block,
            111 to R.color.azure,
            215 to R.color.ochre,
            79 to R.color.jade,
            183 to R.color.lotus,
            114 to R.color.added,
            210 to R.color.removed,
            22 to R.color.added_ground,
            52 to R.color.removed_ground,
            221 to R.color.caution,
            203 to R.color.danger,
        )
    }
}
