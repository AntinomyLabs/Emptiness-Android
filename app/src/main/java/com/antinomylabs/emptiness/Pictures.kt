package com.antinomylabs.emptiness

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.view.ViewGroup.LayoutParams
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.concurrent.thread
import kotlin.math.max

/** The pictures that go with the next message, as small ones in a row. A tap takes one out again. */
class Pictures(private val row: LinearLayout) {
    private val files = mutableListOf<File>()

    /** Puts copies into a folder of the project. */
    fun add(pictures: List<Uri>, project: File) {
        val time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMdd-HHmmss"))
        thread {
            pictures.forEachIndexed { i, picture ->
                val file = File(project, "images/$time-${i + 1}.jpg")
                val result = runCatching { copy(picture, file) }
                row.post {
                    result.onSuccess { show(file) }
                    result.onFailure { Toast.makeText(row.context, it.message, Toast.LENGTH_LONG).show() }
                }
            }
        }
    }

    /** For when the screen is built anew, as when it becomes dark. */
    fun names(): Array<String> = files.map { it.path }.toTypedArray()

    fun restore(names: Array<String>) = names.map(::File).filter { it.exists() }.forEach(::show)

    /** The files to send. After that the row is empty. */
    fun take(): List<File> = files.toList().also {
        files.clear()
        row.removeAllViews()
    }

    /** Models see no more than about this many pixels, and a photo of a phone has ten times as many. */
    private fun copy(picture: Uri, file: File) {
        val source = ImageDecoder.createSource(row.context.contentResolver, picture)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, about, _ ->
            val (width, height) = about.size.width to about.size.height
            val scale = max(width, height).coerceAtLeast(LONGEST_SIDE) / LONGEST_SIDE.toFloat()
            decoder.setTargetSize(max(1, (width / scale).toInt()), max(1, (height / scale).toInt()))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
    }

    private fun show(file: File) {
        val side = (56 * row.resources.displayMetrics.density).toInt()
        val small = ImageView(row.context).apply {
            setImageURI(Uri.fromFile(file))
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = file.name
            setPadding(6, 6, 6, 6)
            setOnClickListener {
                files -= file
                file.delete()
                row.removeView(this)
            }
        }
        files += file
        row.addView(small, LayoutParams(side, side))
    }

    companion object {
        private const val LONGEST_SIDE = 1568

        /** Asks the person for some, without a right to see the others. */
        fun pick(): Intent =
            if (Build.VERSION.SDK_INT >= 33) {
                Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*").putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, 10)
            } else {
                Intent(Intent.ACTION_GET_CONTENT).setType("image/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }

        fun picked(answer: Intent): List<Uri> =
            answer.clipData?.let { clip -> List(clip.itemCount) { clip.getItemAt(it).uri } } ?: listOfNotNull(answer.data)
    }
}
