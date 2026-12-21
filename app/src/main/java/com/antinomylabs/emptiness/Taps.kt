package com.antinomylabs.emptiness

import android.app.Activity
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import java.io.File
import kotlin.concurrent.thread

/** What a tap on something in a terminal leads to: a page, a picture of the conversation, or a file. */
class Taps(private val activity: Activity, private val service: () -> SessionService?) {
    fun listen(pane: Pane) {
        pane.onLink = { link ->
            Sharing.start(activity, Intent(Intent.ACTION_VIEW, Uri.parse(link)).addCategory(Intent.CATEGORY_BROWSABLE))
        }
        pane.onPicture = { name -> pane.open?.let { show(it, name) } }
        pane.findFile = ::find
        pane.onFile = { file, place -> offer(file, pane, place) }
    }

    /** As the agent or the command line wrote it: from the project, or from `/`. Only one that other apps may have. */
    private fun find(open: Open, paths: List<String>): File? {
        val service = service() ?: return null
        val folder = service.projects.folder(open.project)
        return paths.map { if (it.startsWith("/") || it.startsWith("~/")) service.debian.file(it) else File(folder, it) }
            .firstOrNull { it.isFile && Sharing.address(activity, it) != null }
    }

    /** Text and pictures are shown here. Few phones have an app for code or Markdown. */
    private fun offer(file: File, pane: Pane, place: Rect) = Popup(activity).apply {
        val kind = Sharing.kind(file)
        val show: (() -> Unit)? = when {
            kind.startsWith("image/") && kind != SVG -> { -> show(file.name) { file } }
            kind != HTML && Reader.canRead(file) -> { -> Reader.show(activity, file) }
            else -> null
        }
        if (show != null) add(activity.getString(R.string.open_file, file.name), action = show)
        val elsewhere = if (show != null) activity.getString(R.string.open_elsewhere) else activity.getString(R.string.open_file, file.name)
        add(elsewhere) { Sharing.start(activity, Sharing.view(activity, file)) }
        add(R.string.share) { Sharing.start(activity, Sharing.send(activity, file)) }
    }.show(pane.terminal, place)

    /** Which conversation is open there takes a moment to find out. */
    private fun show(open: Open, name: String) {
        val projects = service()?.projects ?: return
        show(name) { open.conversation()?.let { projects.picture(it, name) } }
    }

    private fun show(name: String, find: () -> File?) {
        thread {
            val picture = find()?.let(PictureView::read)
            activity.runOnUiThread {
                if (activity.isDestroyed) return@runOnUiThread
                if (picture == null) activity.say(R.string.no_picture) else PictureView.show(activity, picture, name)
            }
        }
    }

    private companion object {
        /** Better seen as pages and drawings than as what is written in them. */
        const val HTML = "text/html"
        const val SVG = "image/svg+xml"
    }
}
