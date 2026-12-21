package com.antinomylabs.emptiness

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.PrecomputedText
import android.view.View
import android.view.WindowInsets
import android.widget.TextView
import java.io.DataInputStream
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.min

/** A text of a project on a page of its own. Few phones have an app for code or Markdown. */
class Reader : Activity() {
    private val file by lazy { File(intent.getStringExtra(FILE).orEmpty()) }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        Look.chosen(base).configuration()?.let(::applyOverrideConfiguration)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.reader)
        findViewById<View>(R.id.page).setOnApplyWindowInsetsListener { page, insets ->
            val taken = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            page.setPadding(taken.left, taken.top, taken.right, taken.bottom)
            WindowInsets.CONSUMED
        }
        findViewById<TextView>(R.id.name).text = file.name
        findViewById<View>(R.id.close).setOnClickListener { finish() }
        findViewById<View>(R.id.menu).setOnClickListener(::showMenu)
        show(findViewById(R.id.text))
    }

    /** Where the lines break takes a moment to find out for a long text, so that is not done on the main thread. */
    private fun show(view: TextView) {
        val measure = view.textMetricsParams
        thread {
            val start = read(file, MOST) ?: getString(R.string.no_text)
            val text = if (file.length() > MOST) start + "\n\n" + getString(R.string.cut_text) else start
            val measured = PrecomputedText.create(text, measure)
            runOnUiThread { if (!isDestroyed) view.text = measured }
        }
    }

    private fun showMenu(button: View) = Popup(this).apply {
        add(R.string.copy_all) {
            val text = findViewById<TextView>(R.id.text).text.toString()
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(file.name, text))
        }
        add(R.string.open_elsewhere) { Sharing.start(this@Reader, Sharing.view(this@Reader, file)) }
        add(R.string.share) { Sharing.start(this@Reader, Sharing.send(this@Reader, file)) }
    }.show(button)

    companion object {
        private const val FILE = "file"

        /** In bytes. A log can have many times that, and nobody reads it on a phone. */
        private const val MOST = 512 * 1024

        fun show(context: Context, file: File) =
            context.startActivity(Intent(context, Reader::class.java).putExtra(FILE, file.path))

        /** Whether the file is text: programs, archives and the like have a zero near their beginning. */
        fun canRead(file: File) = read(file, 4096) != null

        private fun read(file: File, most: Int): String? = runCatching {
            val bytes = ByteArray(min(file.length(), most.toLong()).toInt())
            DataInputStream(file.inputStream()).use { it.readFully(bytes) }
            bytes.takeIf { 0.toByte() !in it }?.decodeToString()
        }.getOrNull()
    }
}
