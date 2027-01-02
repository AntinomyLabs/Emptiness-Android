package com.antinomylabs.emptiness

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.icu.util.VersionInfo
import android.net.Uri
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Asks GitHub once a day, when the app is opened, whether there is a newer version. The person decides about it: the
 * browser gets it, and Android installs it, if it is signed with the same key.
 */
class Updates(private val activity: Activity, private val onFound: () -> Unit) {
    private val settings = activity.getSharedPreferences("updates", Context.MODE_PRIVATE)

    /** Without the commit of Emptiness that is in it. */
    private val installed = activity.packageManager.getPackageInfo(activity.packageName, 0).versionName!!.substringBefore('+')

    /** The newest version, if that is not this one. */
    val newer get() = settings.getString(NEWEST, null)?.takeIf { VersionInfo.getInstance(it) > VersionInfo.getInstance(installed) }

    /** There is one that the person has not looked at. */
    val isNews get() = newer.let { it != null && it != settings.getString(SEEN, null) }

    /** Without a word when there is none, or no network. Then it asks again at the next start. */
    fun lookDaily() {
        if (System.currentTimeMillis() - settings.getLong(ASKED, 0) !in 0 until DAY_MS) look {}
    }

    /** At the wish of the person, who wants to hear what came of it. */
    fun lookNow() = look { found ->
        when {
            !found -> activity.say(activity.getString(R.string.not_reached))
            newer != null -> offer()
            else -> activity.say(activity.getString(R.string.is_newest, installed))
        }
    }

    private fun look(then: (Boolean) -> Unit) {
        thread {
            val newest = runCatching(::ask).getOrNull()
            if (newest != null) settings.edit().putString(NEWEST, newest).putLong(ASKED, System.currentTimeMillis()).apply()
            activity.runOnUiThread {
                if (activity.isDestroyed) return@runOnUiThread
                onFound()
                then(newest != null)
            }
        }
    }

    /** The page of the newest version leads to one that has it in its address, as in `releases/tag/v0.1.0`. */
    private fun ask(): String {
        val page = URL(PAGE).openConnection() as HttpURLConnection
        try {
            page.requestMethod = "HEAD"
            page.instanceFollowRedirects = false
            page.connectTimeout = PATIENCE_MS
            page.readTimeout = PATIENCE_MS
            page.setRequestProperty("User-Agent", "Emptiness") // the usual one names the phone
            return page.getHeaderField("Location").substringAfterLast("/v").also(VersionInfo::getInstance)
        } finally {
            page.disconnect()
        }
    }

    fun offer() {
        val version = newer ?: return
        settings.edit().putString(SEEN, version).apply()
        onFound()
        AlertDialog.Builder(activity).setTitle(activity.getString(R.string.update_title, version))
            .setMessage(activity.getString(R.string.update_text, installed))
            .setNeutralButton(R.string.what_is_new) { _, _ -> open(PAGE) }
            .setNegativeButton(R.string.later, null)
            .setPositiveButton(R.string.download) { _, _ -> open("$PAGE/download/emptiness.apk") }.show()
    }

    private fun open(address: String) = Sharing.start(activity, Intent(Intent.ACTION_VIEW, Uri.parse(address)))

    private companion object {
        const val PAGE = "https://github.com/AntinomyLabs/Emptiness-Android/releases/latest"
        const val NEWEST = "newest"
        const val SEEN = "seen"
        const val ASKED = "asked"
        const val DAY_MS = 24 * 60 * 60 * 1000L
        const val PATIENCE_MS = 10_000
    }
}
