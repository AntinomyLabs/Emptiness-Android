package com.antinomylabs.emptiness

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.VibrationEffect
import android.os.Vibrator
import android.system.Os
import android.system.OsConstants
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.FutureTask
import kotlin.concurrent.thread

/** What commands can have the phone do. `phone` in Debian asks here, and gets an answer. */
class Phone(private val service: SessionService) {
    /** Where it listens. Nobody can guess the name, so no other app can take it first. */
    val name = "emptiness-${UUID.randomUUID()}"

    private val socket = LocalServerSocket(name)
    private val main = Handler(Looper.getMainLooper())
    private val clipboard = service.getSystemService(ClipboardManager::class.java)
    private val settings = service.getSharedPreferences("phone", Context.MODE_PRIVATE)

    /** Whether commands may read the clipboard, which can hold a password. Only the person decides that. */
    var mayPaste: Boolean
        get() = settings.getBoolean("paste", false)
        set(value) = settings.edit().putBoolean("paste", value).apply()

    init {
        thread(name = "phone") {
            runCatching { while (true) socket.accept().use { runCatching { serve(it) } } }
            socket.close()
        }
    }

    /** Closing alone would not wake the thread that waits. */
    fun end() {
        runCatching { Os.shutdown(socket.fileDescriptor, OsConstants.SHUT_RDWR) }
    }

    private fun serve(client: LocalSocket) {
        client.soTimeout = PATIENCE_MS
        val program = client.peerCredentials
        if (program.uid != Process.myUid()) return
        val request = JSONObject(client.inputStream.bufferedReader().readText())
        val work = FutureTask { answer(request.getString("do"), request.optString("text"), program.pid) }
        main.post(work)
        client.outputStream.write(work.get().toString().toByteArray())
    }

    private fun answer(what: String, text: String, program: Int): JSONObject {
        val answer = JSONObject()
        try {
            when (what) {
                "vibrate" -> vibrate(text.toLong())
                "notify" -> service.tell(text, service.startedBy(program))
                "copy" -> clipboard.setPrimaryClip(ClipData.newPlainText(null, text))
                "paste" -> answer.put("text", paste())
                "open" -> open(text, service.startedBy(program))
                else -> throw IllegalArgumentException("$what is nothing the phone can do")
            }
        } catch (_: ActivityNotFoundException) {
            answer.put("error", "no app on this phone opens it")
        } catch (e: RuntimeException) {
            answer.put("error", e.message ?: e.toString())
        }
        return answer
    }

    /** As a notification would, so that a phone that is to be quiet stays quiet. */
    private fun vibrate(milliseconds: Long) {
        val effect = VibrationEffect.createOneShot(milliseconds.coerceIn(1, LONGEST_MS), VibrationEffect.DEFAULT_AMPLITUDE)
        val use = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build()
        @Suppress("DEPRECATION") // what came after it is not in Android 11
        service.getSystemService(Vibrator::class.java).vibrate(effect, use)
    }

    private fun paste(): String {
        check(mayPaste) { "the person has not allowed it; they can, in the menu of the app" }
        val clip = clipboard.primaryClip ?: error("it is empty, or the app is not on the screen")
        return clip.getItemAt(0).coerceToText(service).toString()
    }

    /** In another app. Android lets this one do so only while it is on the screen, so otherwise the person is asked. */
    private fun open(what: String, terminal: Open?) {
        val address = Uri.parse(what)
        val view = Intent(Intent.ACTION_VIEW).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (address.scheme == "http" || address.scheme == "https") {
            view.setData(address)
        } else {
            val file = outside(what)
            val shared = runCatching { FileProvider.getUriForFile(service, "${service.packageName}.files", file) }
                .getOrElse { throw IllegalArgumentException("only files in /root/work, /tmp and /sdcard can be opened") }
            val kind = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
            view.setDataAndType(shared, kind ?: "text/plain").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (service.viewer != null) {
            service.startActivity(view)
        } else {
            service.tell(service.getString(R.string.tap_to_open, what.removePrefix("/root/work/")), terminal, view)
        }
    }

    /** A file of Debian as the app knows it. Only those in `res/xml/shared.xml` are ever given to another app. */
    private fun outside(path: String) = when {
        path.startsWith("/root/") -> File(service.debian.home, path.removePrefix("/root/"))
        path.startsWith("/sdcard/") -> File(Environment.getExternalStorageDirectory(), path.removePrefix("/sdcard/"))
        else -> File(service.debian.system, path)
    }

    private companion object {
        const val PATIENCE_MS = 2_000
        const val LONGEST_MS = 5_000L
    }
}
