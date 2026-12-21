package com.antinomylabs.emptiness

import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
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
    private val files = mutableListOf<File>()

    /** Of a small picture. */
    private val side = pixels(56)

    private var copies = 0

    /** Something is still being copied. The message has to wait for it. */
    val isBusy get() = copies > 0
    val isEmpty get() = files.isEmpty()
    var onChange: () -> Unit = {}

    fun add(addresses: List<Uri>) {
        val time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMdd-HHmmss"))
        copies += addresses.size
        onChange()
        thread {
            addresses.forEachIndexed { i, address ->
                val result = runCatching { copyPicture(address, "$time-${i + 1}.jpg") ?: copyFile(address) }
                row.post {
                    copies--
                    result.onSuccess(::show)
                    result.onFailure(::tell)
                    onChange()
                }
            }
        }
    }

    /** For when the screen is built anew, as when it becomes dark. */
    fun names(): Array<String> = files.map { it.path }.toTypedArray()

    /** Without names, nothing is left of what was never sent. */
    fun restore(names: Array<String>?) {
        if (names == null) remove(waiting) else names.map(::File).filter { it.exists() }.forEach(::show)
    }

    /** Moves them into a project, and returns where they are in it. After that the row is empty. */
    fun moveTo(project: File): List<String> = files.mapNotNull { file ->
        val place = free(File(project, file.relativeTo(waiting).path))
        runCatching { Files.move(file.toPath(), place.toPath()) }.onFailure(::tell).map { place.relativeTo(project).path }.getOrNull()
    }.also {
        files.clear()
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
            }
        }.getOrNull() ?: return null // a drawing, perhaps, which the model can read as text
        val file = free(File(waiting, "$PICTURES/$name"))
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        return file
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

    private fun show(file: File) {
        val isPicture = file.parentFile?.name == PICTURES
        val shown = if (isPicture) small(file) else label(file)
        shown.contentDescription = file.name
        if (isPicture) shown.setOnClickListener { look(file) }
        val item = View.inflate(row.context, R.layout.attached, null) as FrameLayout
        val size = if (isPicture) side else WRAP_CONTENT
        item.addView(shown, 0, FrameLayout.LayoutParams(size, size))
        item.findViewById<View>(R.id.remove).run {
            contentDescription = context.getString(R.string.remove, file.name)
            setOnClickListener {
                files -= file
                file.delete()
                row.removeView(item)
                onChange()
            }
        }
        files += file
        row.addView(item)
    }

    private fun look(picture: File) = thread {
        val whole = PictureView.read(picture)
        row.post { if (whole != null) PictureView.show(row.context, whole, picture.name) }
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

    private fun label(file: File): View =
        (View.inflate(row.context, R.layout.attachment, null) as TextView).apply { text = file.name }

    companion object {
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

        /** What was picked, or shared. Only what its owner hands out: the path of a file could be one of this app. */
        fun given(intent: Intent): List<Uri> {
            val several = intent.clipData?.let { clip -> List(clip.itemCount, clip::getItemAt) }.orEmpty().mapNotNull(ClipData.Item::getUri)
            return several.ifEmpty { listOfNotNull(intent.data) }.filter { it.scheme == "content" }
        }
    }
}
