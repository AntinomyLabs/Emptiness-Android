package com.antinomylabs.emptiness

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.os.Bundle
import android.os.IBinder
import android.util.TypedValue
import android.view.ContextMenu
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsets.Type
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.TextView
import androidx.drawerlayout.widget.DrawerLayout
import com.termux.terminal.TerminalSession
import com.termux.view.TerminalView
import kotlin.concurrent.thread

/** The terminal, a row of keys, and below them the phone's own way to write a message. The projects are at the side. */
class MainActivity : Activity(), ServiceConnection, SessionService.Viewer, Sidebar.Actions {
    private lateinit var root: DrawerLayout
    private lateinit var scroll: ScrollArea
    private lateinit var terminal: TerminalView
    private lateinit var keys: KeyRow
    private lateinit var message: EditText
    private lateinit var line: InputLine
    private lateinit var notice: TextView
    private lateinit var pictures: Pictures
    private lateinit var sidebar: Sidebar
    private val settings by lazy { getPreferences(MODE_PRIVATE) }
    private var service: SessionService? = null
    private var textSize = 0f

    /** Its letters are half as wide as a Chinese character. The terminal would stretch those to fit any other. */
    private val font by lazy { resources.getFont(R.font.mono) }
    private var visible = false
    private var resetting = false

    /** Shows a picture that does not become whole, as from an editor that hides the cursor. */
    private val showOutput = Runnable { showOutput() }
    private var waits = false

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        Look.chosen(base).configuration()?.let(::applyOverrideConfiguration)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.main)
        root = findViewById(R.id.root)
        scroll = findViewById(R.id.scroll)
        terminal = findViewById(R.id.terminal)
        keys = findViewById(R.id.keys)
        message = findViewById(R.id.message)
        notice = findViewById(R.id.notice)
        pictures = Pictures(findViewById(R.id.pictures))
        state?.getStringArray(PICTURE_NAMES)?.let(pictures::restore)
        sidebar = Sidebar(findViewById(R.id.list), this)
        keepClearOfSystem(findViewById(R.id.content), findViewById(R.id.sidebar))

        line = InputLine(scroll, terminal, findViewById(R.id.cover), message)
        terminal.setTerminalViewClient(Touch())
        useTextSize(settings.getFloat(TEXT_SIZE, sp(14f)))
        terminal.setTypeface(font)
        registerForContextMenu(terminal)
        val clean = Runnable { service?.shown?.cleanOpening() }
        terminal.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            terminal.removeCallbacks(clean)
            if (bottom - top != oldBottom - oldTop) terminal.postDelayed(clean, ANSWER_MS)
        }
        keys.onKey = ::press
        // The next key is for the terminal, not for the message.
        keys.onControl = { if (it) terminal.requestFocus() }

        onClick(R.id.open_sidebar) { openSidebar() }
        onClick(R.id.begin) { service?.shown?.let { onNew(it.project) } }
        onClick(R.id.menu, ::showMenu)
        onClick(R.id.new_project) { askForProject() }
        onClick(R.id.add_picture) { startActivityForResult(Pictures.pick(), PICTURES) }
        onClick(R.id.send) { send() }
        onClick(R.id.to_end) { scroll.returnToEnd() }
        scroll.onAway = { findViewById<View>(R.id.to_end).visibility = if (it) View.VISIBLE else View.GONE }
        bindService(Intent(this, SessionService::class.java), this, BIND_AUTO_CREATE)
        if (!settings.getBoolean(WELCOMED, false)) {
            settings.edit().putBoolean(WELCOMED, true).apply()
            startActivity(Intent(this, Permissions::class.java))
        }
    }

    private fun useTextSize(size: Float) {
        textSize = size
        scroll.useFont(font, size.toInt())
    }

    private fun onClick(id: Int, action: (View) -> Unit) = findViewById<View>(id).setOnClickListener(action)

    private fun keepClearOfSystem(vararg parts: View) = root.setOnApplyWindowInsetsListener { _, insets ->
        val taken = insets.getInsets(Type.systemBars() or Type.displayCutout() or Type.ime())
        parts.forEach { it.setPadding(taken.left, taken.top, taken.right, taken.bottom) }
        WindowInsets.CONSUMED
    }

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        state.putStringArray(PICTURE_NAMES, pictures.names())
    }

    override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
        service = (binder as SessionService.Connection).service
        if (visible) service?.viewer = this
        begin()
        tellStopped()
    }

    override fun onServiceDisconnected(name: ComponentName?) {
        service = null
    }

    override fun onStart() {
        super.onStart()
        visible = true
        service?.viewer = this
        scroll.onOutput()
        tellStopped()
    }

    /** Says when the phone has not let the work go on, and leads to where that is allowed. Once, and once more after that. */
    private fun tellStopped() {
        val seconds = service?.clock?.takeStopped() ?: return
        val mayGoOn = Permissions.mayGoOn(this)
        val told = if (mayGoOn) TOLD_AGAIN else TOLD
        if (seconds == 0L || settings.getBoolean(told, false)) return
        settings.edit().putBoolean(told, true).apply()
        val time = if (seconds < 120) Measure(seconds, MeasureUnit.SECOND) else Measure(seconds / 60, MeasureUnit.MINUTE)
        val words = MeasureFormat.getInstance(resources.configuration.locales[0], MeasureFormat.FormatWidth.WIDE)
        AlertDialog.Builder(this).setTitle(R.string.stopped)
            .setMessage(getString(if (mayGoOn) R.string.stopped_again else R.string.stopped_text, words.format(time)))
            .setNegativeButton(R.string.later, null)
            .setPositiveButton(R.string.settings) { _, _ ->
                if (mayGoOn) Permissions.go(this) else startActivity(Intent(this, Permissions::class.java))
            }.show()
    }

    override fun onStop() {
        visible = false
        service?.viewer = null
        super.onStop()
    }

    override fun onDestroy() {
        unbindService(this)
        super.onDestroy()
    }

    /** From a notification, with the terminal it is about. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val wanted = intent.getStringExtra(SessionService.TERMINAL) ?: return
        service?.open?.find { it.terminal.mHandle == wanted }?.let(::show)
    }

    /** Shows what was open last, or goes on with the last conversation. Before the first one, Debian has to be unpacked. */
    private fun begin() {
        val service = service ?: return
        if (!service.debian.installed) return install(service.debian)
        notice.visibility = View.GONE
        Look.useColors(this, service.open)
        val last = service.projects.conversations().firstOrNull()
        show(
            service.shown?.takeIf { it in service.open } ?: service.open.lastOrNull()
                ?: service.openConversation(last?.project ?: Projects.FIRST, last),
        )
    }

    private fun show(open: Open) {
        root.closeDrawers()
        scroll.toEnd()
        terminal.attachSession(open.terminal)
        service?.shown = open
        line.attach(open)
        findViewById<TextView>(R.id.project).text =
            if (open.isShell) getString(R.string.shell) + " · " + open.project else open.project
        message.setHint(if (open.isShell) R.string.command else R.string.message)
        findViewById<View>(R.id.add_picture).visibility = if (open.isShell) View.INVISIBLE else View.VISIBLE
    }

    private fun install(debian: Debian) {
        showNotice(getString(R.string.installing))
        thread {
            val result = runCatching { debian.install() }
            runOnUiThread {
                val why = result.exceptionOrNull() ?: return@runOnUiThread begin()
                showNotice(getString(R.string.not_installed, why.message), ::begin)
            }
        }
    }

    private fun showNotice(text: String, onTap: (() -> Unit)? = null) {
        notice.visibility = View.VISIBLE
        notice.text = text
        notice.setOnClickListener { onTap?.invoke() }
    }

    private fun send() {
        val open = service?.shown?.takeIf { it.terminal.isRunning } ?: return begin()
        val folder = service!!.projects.path(open.project)
        line.send(pictures.take().map { "$folder/images/${it.name}" })
    }

    /** One of the keys above the field. Some are about what is being written there. */
    private fun press(code: Int) {
        scroll.toEnd()
        val writes = message.hasFocus() && service?.shown?.isShell == false
        when {
            code == KeyEvent.KEYCODE_SLASH && writes -> message.text.insert(message.selectionStart, "/")
            code == KeyEvent.KEYCODE_SLASH -> service?.shown?.terminal?.write("/")
            code in SIDEWAYS && writes && message.text.isNotEmpty() -> message.dispatchKeyEvent(KeyEvent(0, code))
            code == KeyEvent.KEYCODE_ESCAPE && line.isCommand -> message.text.clear()
            else -> {
                if (code == KeyEvent.KEYCODE_TAB) line.complete()
                terminal.handleKeyCode(code, 0)
            }
        }
    }

    @Deprecated("The way that needs no library")
    override fun onActivityResult(request: Int, result: Int, answer: Intent?) {
        val project = service?.shown?.project ?: return
        if (request == PICTURES && answer != null) pictures.add(Pictures.picked(answer), service!!.projects.folder(project))
    }

    private fun showMenu(anchor: View) {
        val service = service ?: return
        val open = service.shown ?: return
        Popup(this).apply {
            // Without the line breaks of the narrow screen, and as the model wrote it.
            if (!open.isShell) add(R.string.copy_answer) { open.terminal.write(InputLine.CLEAR + "/copy\r") }
            add(R.string.copy_all) {
                service.onCopyTextToClipboard(open.terminal, open.terminal.emulator?.screen?.transcriptText)
            }
            add(R.string.paste) { service.onPasteTextFromClipboard(open.terminal) }
            addLine()
            choose(R.string.look, Look.entries.associateWith(Look::title), Look.chosen(this@MainActivity)) {
                Look.choose(this@MainActivity, it)
                recreate()
            }
            add(R.string.may_paste, service.phone.mayPaste) { service.phone.mayPaste = !service.phone.mayPaste }
            add(R.string.permissions) { startActivity(Intent(this@MainActivity, Permissions::class.java)) }
            addLine()
            add(R.string.reset) { askToReset() }
            add(R.string.end) { open.end() }
        }.show(anchor)
    }

    /** What "More" leads to after a long press: the same menu. */
    override fun onCreateContextMenu(menu: ContextMenu, view: View, about: ContextMenu.ContextMenuInfo?) =
        showMenu(findViewById(R.id.menu))

    private fun askToReset() {
        AlertDialog.Builder(this).setTitle(R.string.reset).setMessage(R.string.reset_text)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.reset) { _, _ ->
                resetting = true
                val open = service?.open.orEmpty()
                if (open.isEmpty()) reset() else open.forEach(Open::end)
            }.show()
    }

    private fun reset() {
        resetting = false
        showNotice(getString(R.string.installing))
        thread {
            service?.debian?.uninstall()
            runOnUiThread(::begin)
        }
    }

    @Deprecated("Only for Android 12 and older. On newer ones the sidebar does it itself")
    override fun onBackPressed() {
        if (root.isDrawerOpen(Gravity.START)) root.closeDrawers() else super.onBackPressed()
    }

    private fun openSidebar() {
        sidebar.refresh(service ?: return)
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(root.windowToken, 0)
        root.openDrawer(Gravity.START)
    }

    override fun onEntry(entry: Entry) {
        val service = service ?: return
        show(entry.open?.takeIf { it in service.open } ?: service.openConversation(entry.project, entry.conversation))
    }

    override fun onNew(project: String) {
        service?.let { show(it.openConversation(project, null)) }
    }

    override fun onShell(project: String) {
        service?.let { show(it.openShell(project)) }
    }

    override fun onEntryHeld(entry: Entry, row: View) {
        val service = service ?: return
        Popup(this).apply {
            entry.open?.let { open -> add(R.string.end) { open.end() } }
            // While it is open, Emptiness still writes to it.
            if (entry.open == null && entry.conversation != null) add(R.string.delete) { askToDelete(entry.conversation) }
        }.show(row)
    }

    private fun askToDelete(conversation: Conversation) {
        AlertDialog.Builder(this).setTitle(R.string.delete_title).setMessage(R.string.delete_text)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                service?.projects?.delete(conversation)
                service?.let(sidebar::refresh)
            }.show()
    }

    private fun askForProject() {
        val view = layoutInflater.inflate(R.layout.new_project, null)
        val name = view.findViewById<EditText>(R.id.name)
        AlertDialog.Builder(this).setTitle(R.string.new_project).setView(view)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.create) { _, _ -> service?.projects?.create(name.text.toString())?.let(::onNew) }
            .show()
        name.requestFocus()
    }

    /** A picture arrives in several pieces. It is shown when it is whole, or the cursor would flicker. */
    override fun onOutput() {
        if (service?.shown?.isDrawing != true) {
            showOutput()
        } else if (!waits) {
            waits = true
            terminal.postDelayed(showOutput, PATIENCE_MS)
        }
    }

    private fun showOutput() {
        waits = false
        terminal.removeCallbacks(showOutput)
        scroll.onOutput()
        line.onOutput()
    }

    override fun onEnd(open: Open) {
        val service = service ?: return
        if (resetting) {
            if (service.open.isEmpty()) reset()
            return
        }
        if (root.isDrawerOpen(Gravity.START)) sidebar.refresh(service)
        if (open !== service.shown) return
        when {
            // When something went wrong, the screen says what, and sending starts it again.
            open.terminal.exitStatus > 0 && !open.isEnding -> message.setHint(R.string.ended)
            service.open.isEmpty() -> finishAndRemoveTask()
            else -> show(service.open.last())
        }
    }

    private inner class Touch : ViewClient {
        override fun onScale(scale: Float): Float {
            if (scale in 0.9f..1.1f) return scale
            useTextSize((textSize * if (scale > 1) 1.1f else 1 / 1.1f).coerceIn(sp(7f), sp(32f)))
            settings.edit().putFloat(TEXT_SIZE, textSize).apply()
            return 1f
        }

        /** A tap is for writing. That is done in the terminal itself where it asks for something, as after Ctrl+R. */
        override fun onSingleTapUp(e: MotionEvent?) {
            val place = if (line.isCovered) message else terminal
            place.requestFocus()
            getSystemService(InputMethodManager::class.java).showSoftInput(place, 0)
        }

        /** Whoever writes wants to see where. */
        override fun onKeyDown(keyCode: Int, e: KeyEvent?, session: TerminalSession?): Boolean {
            if (e?.isSystem == false) scroll.toEnd() // not for the volume
            return false
        }

        override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession?): Boolean {
            scroll.toEnd()
            return false
        }

        override fun readControlKey() = keys.control.also {
            if (!it) return@also
            keys.control = false
            // Back to the message, unless the key has led to a question.
            terminal.postDelayed({ if (line.isCovered) message.requestFocus() }, ANSWER_MS)
        }
    }

    private fun sp(size: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, resources.displayMetrics)

    private companion object {
        const val TEXT_SIZE = "text size"
        const val WELCOMED = "welcomed"
        const val TOLD = "told that it was stopped"
        const val TOLD_AGAIN = "told that it was stopped although it may go on"
        const val PICTURES = 1
        const val PICTURE_NAMES = "pictures"
        const val PATIENCE_MS = 100L

        /** Long enough for a program to have seen a key, or the new size of the window. */
        const val ANSWER_MS = 200L

        val SIDEWAYS = listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)
    }
}
