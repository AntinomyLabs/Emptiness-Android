package com.antinomylabs.emptiness

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon

/** What a long press on the icon of the app offers. In the project that was used last, as nothing else is known there. */
object Shortcuts {
    const val NEW = "com.antinomylabs.emptiness.NEW"
    const val SHELL = "com.antinomylabs.emptiness.SHELL"

    /** Anew at every start: the language may have changed. Not those of the manifest, which would end the screen first. */
    fun offer(context: Context) {
        val all = listOf(
            shortcut(context, NEW, R.string.new_conversation, R.drawable.plus),
            shortcut(context, SHELL, R.string.shell, R.drawable.shell),
        )
        runCatching { context.getSystemService(ShortcutManager::class.java).dynamicShortcuts = all }
    }

    private fun shortcut(context: Context, action: String, name: Int, icon: Int) = ShortcutInfo.Builder(context, action)
        .setShortLabel(context.getString(name)).setIcon(Icon.createWithResource(context, icon))
        .setIntent(Intent(context, MainActivity::class.java).setAction(action)).build()
}
