package com.antinomylabs.emptiness

import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.TextView

/** What the person can allow, each with what it is for. Shown at the first start, and from the menu. */
class Permissions : Activity() {
    private val settings by lazy { getPreferences(MODE_PRIVATE) }
    private val rows = mutableListOf<Row>()

    private class Row(val view: View, val about: Int, val aboutGiven: Int, val isGiven: () -> Boolean)

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        Look.chosen(base).configuration()?.let(::applyOverrideConfiguration)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.permissions)
        findViewById<View>(R.id.page).setOnApplyWindowInsetsListener { page, insets ->
            val taken = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            page.setPadding(taken.left, taken.top, taken.right, taken.bottom)
            WindowInsets.CONSUMED
        }
        findViewById<View>(R.id.done).setOnClickListener { finish() }

        add(R.string.background, R.string.background_about, { mayGoOn(this) }, R.string.background_given, ::askToGoOn)
        add(R.string.notifications, R.string.notifications_about, ::mayNotify, ask = ::askToNotify)
        add(R.string.phone_files, R.string.phone_files_about, Environment::isExternalStorageManager) {
            go(this, Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
        }
    }

    private fun add(title: Int, about: Int, isGiven: () -> Boolean, aboutGiven: Int = about, ask: () -> Unit) {
        val list = findViewById<ViewGroup>(R.id.list)
        val row = layoutInflater.inflate(R.layout.permission, list, false)
        row.findViewById<TextView>(R.id.title).setText(title)
        row.setOnClickListener { ask() }
        list.addView(row)
        rows += Row(row, about, aboutGiven, isGiven)
    }

    /** Also when the person comes back from the settings of the phone. */
    override fun onResume() {
        super.onResume()
        for (row in rows) {
            val isGiven = row.isGiven()
            row.view.findViewById<TextView>(R.id.about).setText(if (isGiven) row.aboutGiven else row.about)
            row.view.findViewById<TextView>(R.id.button).run {
                isSelected = isGiven
                setText(if (isGiven) R.string.allowed else R.string.allow)
            }
        }
    }

    private fun askToGoOn() =
        go(this, if (mayGoOn(this)) APP else Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)

    private fun mayNotify() = getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    /** Android asks only until it was refused. After that, only its settings are left. */
    private fun askToNotify() {
        val asks = !settings.getBoolean(ASKED, false) || shouldShowRequestPermissionRationale(POST_NOTIFICATIONS)
        if (Build.VERSION.SDK_INT >= 33 && asks && !mayNotify()) {
            settings.edit().putBoolean(ASKED, true).apply()
            requestPermissions(arrayOf(POST_NOTIFICATIONS), 0)
        } else {
            go(this, Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        }
    }

    companion object {
        private const val ASKED = "asked"

        /** The page of an app in the settings. Every phone has it, and what its maker has added is there, too. */
        private const val APP = Settings.ACTION_APPLICATION_DETAILS_SETTINGS

        fun mayGoOn(context: Context) =
            context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

        /** Opens a page of the phone's settings about this app. */
        fun go(context: Context, page: String = APP) {
            val app = Uri.parse("package:" + context.packageName)
            val intent = Intent(page).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            if (page != Settings.ACTION_APP_NOTIFICATION_SETTINGS) intent.data = app
            runCatching { context.startActivity(intent) }.onFailure { context.startActivity(Intent(APP, app)) }
        }
    }
}
