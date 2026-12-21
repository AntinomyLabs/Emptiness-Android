package com.antinomylabs.emptiness

import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.min

/**
 * What goes with the next message, in a row above it: pictures as small ones, other files by name. A tap on a picture
 * shows it whole, and the button on its corner takes it out.
 */
class Attachments(private val row: LinearLayout) {
    /** Copies wait here, in the folders that they will have in the project. Which project that is, the message decides. */
    private val waiting = File(row.context.cacheDir, "attached")
    private val items = mutableListOf<Item>()

    /** Of a small picture. */
    private val side = pixels(56)

    /** Something is still being copied. The message has to wait for it. */
    val isBusy get() = items.any { it.file == null }
    val isEmpty get() = items.isEmpty()
    var onChange: () -> Unit = {}

    fun add(addresses: List<Uri>) {
        val time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMdd-HHmmss"))
        val coming = addresses.map { Item() }
        onChange()
        thread {
            for ((i, item) in coming.withIndex()) {
                if (item.isOut) continue
                val result = runCatching { copyPicture(addresses[i], "$time-${i + 1}.jpg") ?: copyFile(addresses[i]) }
                row.post {
                    result.onSuccess { if (item.isOut) it.delete() else item.show(it) }
                    result.onFailure { if (!item.isOut) item.takeOut().also { _ -> tell(it) } }
                    onChange()
                }
            }
        }
    }

    /** For when the screen is built anew, as when it becomes dark. */
    fun names(): Array<String> = items.mapNotNull { it.file?.path }.toTypedArray()

    /** The person leaves the screen for good, but perhaps only to look something up. */
    fun keep() {
        left = names()
    }

    /** Without names, nothing is left of what was never sent. */
    fun restore(names: Array<String>?) {
        val there = names ?: left
        left = null
        if (there == null) remove(waiting) else there.map(::File).filter { it.exists() }.forEach { Item().show(it) }
    }

    /** Moves them into a project, and returns where they are in it. After that the row is empty. */
    fun moveTo(project: File): List<String> = items.mapNotNull { it.file }.mapNotNull { file ->
        // The project can have a file with the name of the folder.
        val folder = File(project, file.parentFile!!.name).takeIf { it.isDirectory || it.mkdirs() } ?: project
        val place = free(File(folder, file.name))
        runCatching { Files.move(file.toPath(), place.toPath()) }.onFailure(::tell).map { place.relativeTo(project).path }.getOrNull()
    }.also {
        items.clear()
        row.removeAllViews()
    }

    private fun tell(why: Throwable) = Toast.makeText(row.context, why.message, Toast.LENGTH_LONG).show()

    /** Models see no more than about this many pixels, and a photo of a phone has ten times as many. */
    private fun copyPicture(address: Uri, name: String): File? {
        val resolver = row.context.contentResolver
        if (resolver.getType(address)?.startsWith("image/") != true) return null
        val bitmap = runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, address)) { decoder, about, _ ->
                val (width, height) = about.size.width to about.size.height
                val scale = max(width, height).coerceAtLeast(LONGEST_SIDE) / LONGEST_SIDE.toFloat()
                decoder.setTargetSize(max(1, (width / scale).toInt()), max(1, (height / scale).toInt()))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                // What can be seen through would become black, and with it the dark words of a drawing.
                decoder.setPostProcessor { canvas ->
                    canvas.drawColor(Color.WHITE, BlendMode.DST_OVER)
                    PixelFormat.OPAQUE
                }
            }
        }.getOrNull() ?: return null // a drawing, perhaps, which the model can read as text
        val file = free(File(waiting, "$PICTURES/$name"))
        val isWhole = file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        if (isWhole) return file
        file.delete()
        throw IOException(row.context.getString(R.string.not_attached))
    }

    private fun copyFile(address: Uri): File {
        val file = free(File(waiting, "$FILES/${name(address)}"))
        val source = row.context.contentResolver.openInputStream(address) ?: error("$address is empty")
        runCatching { source.use { from -> file.outputStream().use(from::copyTo) } }.onFailure { file.delete() }.getOrThrow()
        return file
    }

    /** What the other app calls it, without what would end a path, or the quotes around it. */
    private fun name(address: Uri): String {
        val column = arrayOf(OpenableColumns.DISPLAY_NAME)
        val given = runCatching {
            row.context.contentResolver.query(address, column, null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: address.lastPathSegment.orEmpty()
        return given.replace(Regex("""[/:'\p{Cntrl}]"""), "-").takeLast(LONGEST_NAME).trimStart('.').ifBlank { "file" }
    }

    /** The same place, or one beside it when something is there already. */
    private fun free(wanted: File): File {
        wanted.parentFile?.mkdirs()
        val others = generateSequence(2) { it + 1 }
            .map { File(wanted.parentFile, "${wanted.nameWithoutExtension}-$it.${wanted.extension}".trimEnd('.')) }
        return (sequenceOf(wanted) + others).first { !it.exists() }
    }

    /** One of them. It has no file until that is copied, which can take long from a server. */
    private inner class Item {
        private val view = View.inflate(row.context, R.layout.attached, null) as FrameLayout
        var file: File? = null
            private set

        @Volatile var isOut = false
            private set

        init {
            put(label(row.context.getString(R.string.copying)), row.context.getString(R.string.copying), WRAP_CONTENT)
            view.findViewById<View>(R.id.remove).setOnClickListener {
                takeOut()
                onChange()
            }
            items += this
            row.addView(view)
        }

        fun show(copy: File) {
            file = copy
            view.removeViewAt(0)
            if (copy.parentFile?.name != PICTURES) return put(label(copy.name), copy.name, WRAP_CONTENT)
            put(small(copy).apply { setOnClickListener { look(copy) } }, copy.name, side)
        }

        private fun put(shown: View, name: String, size: Int) {
            shown.contentDescription = name
            view.addView(shown, 0, FrameLayout.LayoutParams(size, size))
            view.findViewById<View>(R.id.remove).contentDescription = view.context.getString(R.string.remove, name)
        }

        fun takeOut() {
            isOut = true
            items -= this
            file?.delete()
            row.removeView(view)
        }
    }

    private fun look(picture: File) = thread {
        val whole = PictureView.read(picture)
        row.post { if (whole != null && row.isAttachedToWindow) PictureView.show(row.context, whole, picture.name) }
    }

    /** In the size that it has for the model, a picture would take seven megabytes of memory. */
    private fun small(picture: File) = ImageView(row.context).apply {
        val bitmap = runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(picture)) { decoder, about, _ ->
                decoder.setTargetSampleSize(max(1, min(about.size.width, about.size.height) / side))
            }
        }
        setImageBitmap(bitmap.getOrNull())
        scaleType = ImageView.ScaleType.CENTER_CROP
    }

    private fun pixels(size: Int) = (size * row.resources.displayMetrics.density).toInt()

    private fun label(name: String): View =
        (View.inflate(row.context, R.layout.attachment, null) as TextView).apply { text = name }

    companion object {
        /** What was in the row of a screen that is gone. */
        private var left: Array<String>? = null

        private const val LONGEST_SIDE = 1568
        private const val LONGEST_NAME = 80 // of three bytes each, and 255 bytes are what a file may have
        private const val PICTURES = "images"
        private const val FILES = "files"

        /** Asks the person for some pictures, without a right to see the others. */
        fun pickPictures(): Intent =
            if (Build.VERSION.SDK_INT >= 33) {
                Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*").putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, 10)
            } else {
                Intent(Intent.ACTION_GET_CONTENT).setType("image/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }

        fun pickFiles(): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)

        fun picked(answer: Intent): List<Uri> {
            val several = answer.clipData?.let { clip -> List(clip.itemCount, clip::getItemAt) }.orEmpty().mapNotNull(ClipData.Item::getUri)
            return several.ifEmpty { listOfNotNull(answer.data) }.filter { it.scheme == "content" }
        }

        /**
         * What another app shares. With a page, there can be a small picture of it elsewhere, which is not meant. Only what
         * its owner hands out: the path of a file could be one of this app.
         */
        @Suppress("DEPRECATION") // what came after it is not in Android 11
        fun shared(intent: Intent): List<Uri> = when (val stream = intent.extras?.get(Intent.EXTRA_STREAM)) {
            is Uri -> listOf(stream)
            is List<*> -> stream.filterIsInstance<Uri>()
            else -> emptyList()
        }.filter { it.scheme == "content" }
    }
}
