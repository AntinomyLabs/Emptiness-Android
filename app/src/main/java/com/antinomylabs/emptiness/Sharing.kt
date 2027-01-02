package com.antinomylabs.emptiness

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/** Files of Debian in other apps. Only those that `res/xml/shared.xml` names can be given to them: not the sign-in. */
object Sharing {
    private val OPEN = listOf("home/work", "debian/tmp")
    private val TEXTS = setOf("md", "ts", "tsx", "js", "mjs", "jsx", "json", "sql", "sh", "rs", "py", "toml", "yaml", "yml")

    /** For another app, or null when it may not have it. */
    fun address(context: Context, file: File): Uri? = runCatching {
        // A command can put a link in the place of a folder that is named there, and that could lead to the sign-in.
        val files = context.filesDir.canonicalPath
        val place = file.canonicalPath
        if (place.startsWith("$files/") && OPEN.none { place.startsWith("$files/$it/") }) return null
        FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }.getOrNull()

    /** Most code has no kind of its own, or one that no app of a phone knows. For Android, `ts` is a film. */
    fun kind(file: File): String {
        val extension = file.extension.lowercase()
        val known = if (extension in TEXTS) null else MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
        return known ?: "text/plain"
    }

    fun view(context: Context, file: File): Intent? = address(context, file)?.let {
        Intent(Intent.ACTION_VIEW).setDataAndType(it, kind(file)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun send(context: Context, file: File): Intent? = address(context, file)?.let {
        val send = Intent(Intent.ACTION_SEND).setType(kind(file)).putExtra(Intent.EXTRA_STREAM, it)
        Intent.createChooser(send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), file.name)
    }

    /** Goes to another app, if there is one for it. */
    fun start(context: Context, other: Intent?) {
        runCatching { context.startActivity(other!!) }.onFailure { context.say(R.string.no_app) }
    }
}

/** A few words that go away by themselves. */
fun Context.say(text: Int) = say(getString(text))

fun Context.say(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
