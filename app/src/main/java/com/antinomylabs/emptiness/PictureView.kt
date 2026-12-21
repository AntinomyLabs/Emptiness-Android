package com.antinomylabs.emptiness

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.ImageView
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * A picture on the whole screen. Two fingers make it larger, one moves it, a double tap goes from one size to the other,
 * and a tap closes it.
 */
class PictureView(context: Context) : ImageView(context) {
    private val shown = Matrix()

    /** The size at which all of it is seen. */
    private var whole = 1f
    private val size get() = FloatArray(9).also(shown::getValues)[Matrix.MSCALE_X]

    var onTap: () -> Unit = {}

    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val factor = detector.scaleFactor.coerceIn(whole / size, LARGEST * whole / size)
            shown.postScale(factor, factor, detector.focusX, detector.focusY)
            keepIn()
            return true
        }
    })

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onScroll(first: MotionEvent?, now: MotionEvent, x: Float, y: Float): Boolean {
            shown.postTranslate(-x, -y)
            keepIn()
            return true
        }

        override fun onDoubleTap(tap: MotionEvent): Boolean {
            val factor = (if (size > whole * 1.01f) whole else LARGER * whole) / size
            shown.postScale(factor, factor, tap.x, tap.y)
            keepIn()
            return true
        }

        override fun onSingleTapConfirmed(tap: MotionEvent): Boolean {
            onTap()
            return true
        }
    })

    init {
        gestures.setIsLongpressEnabled(false) // after one, a finger could no longer move the picture
        scaleType = ScaleType.MATRIX
        setBackgroundColor(Color.BLACK)
    }

    override fun setImageBitmap(bitmap: Bitmap?) {
        super.setImageBitmap(bitmap)
        showWhole()
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        showWhole()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        pinch.onTouchEvent(event)
        gestures.onTouchEvent(event)
        return true
    }

    private fun showWhole() {
        val picture = drawable ?: return
        if (width == 0 || height == 0) return
        whole = min(width / picture.intrinsicWidth.toFloat(), height / picture.intrinsicHeight.toFloat())
        shown.setScale(whole, whole)
        keepIn()
    }

    /** No more black at an edge than needed. Where the picture is smaller than the screen, it is in the middle. */
    private fun keepIn() {
        val picture = drawable ?: return
        val box = RectF(0f, 0f, picture.intrinsicWidth.toFloat(), picture.intrinsicHeight.toFloat()).also(shown::mapRect)
        fun move(start: Float, end: Float, room: Int) = when {
            end - start <= room -> (room - (end - start)) / 2 - start
            start > 0 -> -start
            end < room -> room - end
            else -> 0f
        }
        shown.postTranslate(move(box.left, box.right, width), move(box.top, box.bottom, height))
        imageMatrix = shown
    }

    companion object {
        /** How much larger than the whole picture it can be made. */
        private const val LARGEST = 8f
        private const val LARGER = 2.5f

        /** More pixels on a side than a screen can draw at once. */
        private const val MOST_PIXELS = 4096

        /** Takes a moment, so not on the main thread. */
        fun read(file: File): Bitmap? = runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, about, _ ->
                decoder.setTargetSampleSize(max(1, max(about.size.width, about.size.height) / MOST_PIXELS + 1))
            }
        }.getOrNull()

        fun show(context: Context, picture: Bitmap, name: String) {
            val screen = Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
            val view = PictureView(context).apply {
                setImageBitmap(picture)
                contentDescription = name
                onTap = screen::dismiss
            }
            screen.setContentView(view)
            screen.show()
        }
    }
}
