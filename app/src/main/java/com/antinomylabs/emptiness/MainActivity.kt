package com.antinomylabs.emptiness

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.res.Configuration
import android.graphics.Rect
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.text.Editable
import android.text.TextWatcher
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
import android.widget.ImageButton
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.drawerlayout.widget.DrawerLayout
import com.termux.terminal.TerminalSession
import java.io.File
import kotlin.concurrent.thread

/**
 * A conversation, the command line of its project below it, a row of keys, and the phone's own way to write to one of the
 * two. The projects are at the side.
 */
class MainActivity : Activity(), ServiceConnection, SessionService.Viewer, Sidebar.Actions {
    private lateinit var root: DrawerLayout
    private lateinit var split: Split
    private lateinit var upper: Pane
    private lateinit var lower: Pane

    /** The one that the field and the keys are for. */
    private lateinit var active: Pane
    private lateinit var keys: KeyRow
    private lateinit var message: Field
    private lateinit var line: InputLine
    private lateinit var notice: TextView
    private lateinit var attachments: Attachments
    private lateinit var signIn: View
    private lateinit var answers: Answers
    private lateinit var send: SendButton
    private lateinit var sidebar: Sidebar
    private lateinit var side: Side
    private val settings by lazy { getPreferences(MODE_PRIVATE) }
    private var service: SessionService? = null
    private var textSize = 0f

    /** Its letters are half as wide as a Chinese character. The terminal would stretch those to fit any other. */
    private val font by lazy { resources.getFont(R.font.mono) }
    private var visible = false
    private var resetting = false

    /** Another app has given something for a message, which a command line has no use for. */
    private var isShared = false

    /** How much of the screen the command line had before the screen was built anew. */
    private var oldShare = 0f
    private var wasLower = false

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        Look.chosen(base).configuration()?.let(::applyOverrideConfiguration)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.main)
        root = findViewById(R.id.root)
        keys = findViewById(R.id.keys)
        message = findViewById(R.id.message)
        notice = findViewById(R.id.notice)
        signIn = findViewById(R.id.sign_in)
        answers = Answers(findViewById(R.id.answers))
        send = findViewById(R.id.send)
        attachments = Attachments(findViewById(R.id.attachments))
        attachments.restore(state?.getStringArray(ATTACHED))
        sidebar = Sidebar(findViewById(R.id.list), this)
        side = Side(root, findViewById(R.id.row), findViewById(R.id.sidebar))
        side.fit(resources.configuration)
        findViewById<ListView>(R.id.list).emptyView = findViewById(R.id.nothing_found)
        val search = findViewById<EditText>(R.id.search)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(text: Editable?) = sidebar.search(text.toString())
        })
        root.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            // What was looked for is forgotten, so that all is there the next time.
            override fun onDrawerClosed(drawer: View) = search.text.clear()
        })
        keepClearOfSystem(findViewById(R.id.content), findViewById(R.id.sidebar))
        keepFieldInSight(findViewById(R.id.content))

        upper = Pane(findViewById(R.id.upper)) {
            line.onOutput()
            showState()
        }
        lower = Pane(findViewById(R.id.lower))
        active = upper
        line = InputLine(upper.scroll, upper.terminal, upper.view.findViewById(R.id.cover), message)
        for (pane in listOf(upper, lower)) {
            pane.terminal.setTerminalViewClient(Touch(pane))
            pane.scroll.onTap = { write(pane) }
            pane.onLink = ::follow
            pane.onPicture = { name -> pane.open?.let { look(it, name) } }
            pane.findFile = ::file
            pane.onFile = { file, place -> offer(file, pane, place) }
            pane.onEnter = { if (line.isCommand) send() else pane.open?.send() }
            registerForContextMenu(pane.terminal)
        }
        useTextSize(settings.getFloat(TEXT_SIZE, resources.getDimension(R.dimen.text)))
        val clean = Runnable { upper.open?.cleanOpening() }
        upper.terminal.addOnLayoutChangeListener { view, _, top, _, bottom, _, oldTop, _, oldBottom ->
            view.removeCallbacks(clean)
            if (bottom - top != oldBottom - oldTop) view.postDelayed(clean, ANSWER_MS)
        }
        keys.onKey = ::press
        // The next key is for the terminal, not for the message.
        keys.onControl = { if (it) active.terminal.requestFocus() }

        split = findViewById(R.id.split)
        split.onShare = ::onShare
        message.setText(state?.getString(WRITING))
        oldShare = state?.getFloat(SHARE) ?: 0f
        wasLower = state?.getBoolean(LOWER) == true
        onClick(R.id.bar) { activate(if (active === lower && !split.isWhole) upper else lower) }
        onClick(R.id.beside) { if (split.isOpen) split.share = 0f else openShell(split.usual) }
        onClick(R.id.close) { split.share = 0f }
        onClick(R.id.whole) { split.share = if (split.isWhole) split.usual else 1f }
        onClick(R.id.quote) { quote() }

        onClick(R.id.open_sidebar) { openSidebar() }
        onClick(R.id.project) { openSidebar() }
        onClick(R.id.begin) { service?.shown?.let { onNew(it.project) } }
        onClick(R.id.menu, ::showMenu)
        onClick(R.id.new_project) { askForProject() }
        onClick(R.id.sign_in, ::chooseProvider)
        onClick(R.id.attach) { button ->
            Popup(this).apply {
                add(R.string.pictures) { startActivityForResult(Attachments.pickPictures(), PICK) }
                add(R.string.files) { startActivityForResult(Attachments.pickFiles(), PICK) }
            }.show(button)
        }
        send.onSend = ::send
        send.onStop = { active.terminal.handleKeyCode(KeyEvent.KEYCODE_ESCAPE, 0) }
        line.onWrite = ::showState
        attachments.onChange = ::showState
        if (state == null) take(intent)
        bindService(Intent(this, SessionService::class.java), this, BIND_AUTO_CREATE)
        if (!settings.getBoolean(WELCOMED, false)) {
            settings.edit().putBoolean(WELCOMED, true).apply()
            startActivity(Intent(this, Permissions::class.java))
        }
    }

    private fun useTextSize(size: Float) {
        textSize = size
        listOf(upper, lower).forEach { it.scroll.useFont(font, size.toInt()) }
        message.useTextSize(size)
    }

    private fun onClick(id: Int, action: (View) -> Unit) = findViewById<View>(id).setOnClickListener(action)

    private fun keepClearOfSystem(vararg parts: View) = root.setOnApplyWindowInsetsListener { _, insets ->
        val taken = insets.getInsets(Type.systemBars() or Type.displayCutout() or Type.ime())
        parts.forEach { it.setPadding(taken.left, taken.top, taken.right, taken.bottom) }
        WindowInsets.CONSUMED
    }

    /**
     * Above the keyboard of a phone on its side there is little room. The field is what counts then, and the last lines
     * of the terminal: the bar at the top and the row of keys make way until the keyboard closes.
     */
    private fun keepFieldInSight(content: View) = content.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
        val isLow = bottom - top - content.paddingTop - content.paddingBottom < dp(LOW_DP)
        val shown = if (isLow) View.GONE else View.VISIBLE
        val parts = listOf(findViewById<View>(R.id.top), keys)
        // Not while it is being laid out.
        if (parts.any { it.visibility != shown }) content.post { parts.forEach { it.visibility = shown } }
    }

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        state.putStringArray(ATTACHED, attachments.names())
        state.putFloat(SHARE, split.share)
        // While the terminals go on, each has what was being written for it.
        if (!isChangingConfigurations && !line.isSecret) state.putString(WRITING, message.text.toString())
        state.putBoolean(LOWER, active === lower)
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
        listOf(upper, lower).forEach { it.scroll.onOutput() }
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
        if (isChangingConfigurations) line.keep()
        // After an exit, the next screen can be there before this one is gone.
        if (service?.viewer === this) service?.viewer = null
        super.onStop()
    }

    override fun onDestroy() {
        unbindService(this)
        super.onDestroy()
    }

    /** From a notification, with the terminal it is about, or from another app. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
        val wanted = intent.getStringExtra(SessionService.TERMINAL) ?: return
        service?.open?.find { it.terminal.mHandle == wanted }?.let(::show)
    }

    /** What another app shares waits beside the message. The person says what is to be done with it, and where. */
    private fun take(shared: Intent) {
        // From the list of recent apps, the same comes once more.
        val isOld = shared.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (isOld || shared.action != Intent.ACTION_SEND && shared.action != Intent.ACTION_SEND_MULTIPLE) return
        isShared = true
        if (service != null) begin() // the command line would take it for a command
        attachments.add(Attachments.given(shared))
        val words = listOf(Intent.EXTRA_SUBJECT, Intent.EXTRA_TEXT).mapNotNull(shared::getCharSequenceExtra)
        val text = listOf(message.text.trim()).plus(words).filter(CharSequence::isNotBlank).distinct().joinToString("\n")
        message.setText(text)
        message.setSelection(text.length)
    }

    /** Shows what was open last, or goes on with the last conversation. Before the first one, Debian has to be unpacked. */
    private fun begin() {
        val service = service ?: return
        if (!service.debian.installed) return install(service.debian)
        notice.visibility = View.GONE
        Look.useColors(this, service.open)
        val shell = service.beside.takeIf { oldShare > 0 || split.isOpen }
        val open = service.open.filter { !it.isEnding && it !== shell && !(isShared && it.isShell) }
        isShared = false
        show(
            service.shown?.takeIf { it in open } ?: open.lastOrNull()
                ?: service.projects.conversations().firstOrNull().let { service.openConversation(it?.project ?: Projects.FIRST, it) },
        )
        // The screen was built anew, as when it becomes dark.
        if (oldShare > 0 && shell in service.open) {
            openShell(oldShare)
            if (!wasLower) activate(upper)
        }
        oldShare = 0f
    }

    private fun show(open: Open) {
        root.closeDrawers()
        // It cannot be in two places.
        if (open === lower.open || open.isShell) split.share = 0f
        upper.show(open)
        service?.shown = open
        findViewById<TextView>(R.id.project).text =
            if (open.isShell) getString(R.string.shell) + " · " + open.project else open.project
        refreshBeside()
        findViewById<View>(R.id.beside).visibility = if (open.isShell) View.GONE else View.VISIBLE
        if (split.isWhole) split.share = split.usual
        if (split.isOpen && lower.open?.project != open.project) openShell(split.share)
        activate(upper)
    }

    /** The command line of the same project, below the conversation. */
    private fun openShell(share: Float) {
        val service = service ?: return
        val shell = service.openShell(upper.open?.project ?: return)
        root.closeDrawers()
        service.beside = shell
        lower.show(shell)
        split.share = share
        activate(lower)
    }

    private fun onShare() {
        if (!split.isOpen) {
            lower.leave()
            service?.beside = null
        }
        findViewById<ImageButton>(R.id.whole).run {
            setImageResource(if (split.isWhole) R.drawable.half else R.drawable.whole)
            contentDescription = getString(if (split.isWhole) R.string.half else R.string.whole)
        }
        if (!split.isOpen) activate(upper) else if (split.isWhole) activate(lower)
        service?.look()
    }

    /** The field and the keys are for this one from now on. */
    private fun activate(pane: Pane) {
        val open = pane.open ?: return
        if (active.terminal.isFocused) pane.terminal.requestFocus()
        active = pane
        split.isLowerActive = pane === lower
        line.attach(open, upper.open)
        findViewById<TextView>(R.id.bar_title).setTextColor(getColor(if (pane === lower) R.color.ink else R.color.mute))
        findViewById<View>(R.id.attach).visibility = if (open.isShell) View.GONE else View.VISIBLE
        findViewById<View>(R.id.attachments).visibility = if (open.isShell) View.GONE else View.VISIBLE
        showState()
        service?.look()
    }

    /** What the command line shows goes into the message, so that the person can ask about it. */
    private fun quote() {
        val text = lower.text()
        if (text.isEmpty()) return
        if (split.isWhole) split.share = split.usual
        activate(upper)
        if (message.text.isNotBlank()) message.append("\n")
        message.append("```\n$text\n```\n")
        message.requestFocus()
    }

    /** What can be done now, besides writing. */
    private fun showState() {
        val open = active.open ?: return
        // Without the button, one would have to know the command.
        val needsSignIn = !open.isShell && !open.asks && service?.projects?.isSignedIn == false
        signIn.visibility = if (needsSignIn) View.VISIBLE else View.GONE
        answers.show(upper.open)
        val hasNothing = message.text.isBlank() && attachments.isEmpty
        // The line is not covered while a list is open, and that needs the Enter key.
        send.show(canSend = !attachments.isBusy, canStop = open.works && hasNothing && !attachments.isBusy && line.isCovered)
    }

    private fun chooseProvider(button: View) = Popup(this).apply {
        // Written down when the app was built: each by what `/login` calls it, then by its name.
        for (provider in assets.open("providers").bufferedReader().use { it.readLines() }) {
            val (id, name) = provider.split(" ", limit = 2)
            add(name) { upper.open?.run { write("/login $id"); send() } }
        }
    }.show(button)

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
        val open = active.open?.takeIf { it.terminal.isRunning } ?: return begin()
        // Emptiness would take the letters for answers, and the message would be lost.
        if (open.asks && !line.isSecret && message.text.isNotBlank()) return say(R.string.answer_first)
        val projects = service!!.projects
        val files = if (open.isShell) emptyList() else attachments.moveTo(projects.folder(open.project))
        line.send(files.map { projects.path(open.project) + "/" + it })
    }

    /** One of the keys above the field. Some are about what is being written there. */
    private fun press(code: Int) {
        active.scroll.toEnd()
        val writes = message.hasFocus() && active.open?.isShell == false
        when {
            code == KeyEvent.KEYCODE_SLASH && writes -> message.text.insert(message.selectionStart, "/")
            code == KeyEvent.KEYCODE_SLASH -> active.open?.terminal?.write("/")
            code in SIDEWAYS && writes && message.text.isNotEmpty() -> message.dispatchKeyEvent(KeyEvent(0, code))
            code == KeyEvent.KEYCODE_ESCAPE && line.isCommand -> message.text.clear()
            else -> {
                if (code == KeyEvent.KEYCODE_TAB) line.complete()
                active.terminal.handleKeyCode(code, 0)
            }
        }
    }

    @Deprecated("The way that needs no library")
    override fun onActivityResult(request: Int, result: Int, answer: Intent?) {
        if (request == PICK && answer != null) attachments.add(Attachments.given(answer))
    }

    private fun showMenu(anchor: View) {
        val service = service ?: return
        val open = active.open ?: return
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
            add(R.string.end_this) { open.end() }
            add(R.string.exit) { if (service.open.any { it.works }) askToExit() else service.exit() }
        }.show(anchor)
    }

    private fun askToExit() {
        AlertDialog.Builder(this).setTitle(R.string.exit_title).setMessage(R.string.exit_text)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.exit) { _, _ -> service?.exit() }.show()
    }

    /** What "More" leads to after a long press: the same menu. */
    override fun onCreateContextMenu(menu: ContextMenu, view: View, about: ContextMenu.ContextMenuInfo?) {
        activate(if (view === lower.terminal) lower else upper)
        showMenu(findViewById(R.id.menu))
    }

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
        side.openOrHide()
    }

    override fun onConfigurationChanged(changed: Configuration) {
        super.onConfigurationChanged(changed)
        side.fit(changed)
        service?.let(sidebar::refresh)
    }

    override fun onEntry(entry: Entry) {
        val service = service ?: return
        show(entry.open?.takeIf { it in service.open } ?: service.openConversation(entry.project, entry.conversation))
    }

    override fun onNew(project: String) {
        service?.let { show(it.openConversation(project, null)) }
    }

    override fun onShell(project: String) {
        val isHere = upper.open?.let { !it.isShell && it.project == project } == true
        if (isHere) openShell(1f) else service?.let { show(it.openShell(project)) }
    }

    override fun onEntryHeld(entry: Entry, row: View) {
        val service = service ?: return
        Popup(this).apply {
            entry.conversation?.let { one -> add(R.string.rename) { askForName(one) } }
            entry.open?.let { open -> add(R.string.end) { open.end() } }
            // While it is open, Emptiness still writes to it.
            if (entry.open == null && entry.conversation != null) add(R.string.delete) { askToDelete(entry.conversation) }
        }.show(row)
    }

    override fun onProjectHeld(project: String, row: View) {
        val service = service ?: return
        // Something has to be there to show.
        if (service.projects.names().size < 2) return say(R.string.last_project)
        Popup(this).apply { add(R.string.delete_project) { askToDelete(project) } }.show(row)
    }

    private fun askToDelete(project: String) {
        AlertDialog.Builder(this).setTitle(getString(R.string.delete_project_title, project))
            .setMessage(R.string.delete_project_text).setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ -> delete(project) }.show()
    }

    /** Without anything open the app would close, so something of another project is shown first. */
    private fun delete(project: String) {
        val service = service ?: return
        // Or the other project would get a command line beside it, too.
        if (lower.open?.project == project) split.share = 0f
        if (upper.open?.project == project || lower.open?.project == project) {
            val other = service.projects.conversations().firstOrNull { it.project != project }
            show(
                service.open.lastOrNull { it.project != project && !it.isEnding }
                    ?: service.openConversation(other?.project ?: service.projects.names().first { it != project }, other),
            )
        }
        service.delete(project) { sidebar.refresh(service) }
    }

    private fun askToDelete(conversation: Conversation) {
        AlertDialog.Builder(this).setTitle(R.string.delete_title).setMessage(R.string.delete_text)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                service?.projects?.delete(conversation)
                service?.let(sidebar::refresh)
            }.show()
    }

    private fun askForProject() = ask(R.string.new_project, R.string.project_name, R.string.create) { name ->
        service?.projects?.create(name)?.let(::onNew)
    }

    private fun askForName(conversation: Conversation) =
        ask(R.string.rename, R.string.first_words, R.string.save, conversation.title) { name ->
            service?.projects?.rename(conversation, name)
            service?.let(sidebar::refresh)
        }

    private fun ask(title: Int, hint: Int, yes: Int, old: String = "", action: (String) -> Unit) {
        val view = layoutInflater.inflate(R.layout.name, null)
        val name = view.findViewById<EditText>(R.id.name)
        name.setHint(hint)
        name.setText(old)
        name.selectAll()
        AlertDialog.Builder(this).setTitle(title).setView(view).setNegativeButton(R.string.cancel, null)
            .setPositiveButton(yes) { _, _ -> action(name.text.toString()) }.show()
        name.requestFocus()
    }

    override fun sees(open: Open) = open === upper.open && split.showsUpper || open === lower.open && split.showsLower

    override fun onOutput(open: Open) = (if (open === lower.open) lower else upper).onOutput()

    override fun onChange(open: Open) = refreshBeside()

    /** Beside the conversation the list is always seen. */
    private fun refreshBeside() {
        if (side.isBeside && side.isOpen) service?.let(sidebar::refresh)
    }

    override fun onEnd(open: Open) {
        val service = service ?: return
        if (resetting) {
            if (service.open.isEmpty()) reset()
            return
        }
        if (side.isOpen) sidebar.refresh(service)
        if (open === lower.open) split.share = 0f
        if (open !== service.shown) return
        when {
            // When something went wrong, the screen says what, and sending starts it again.
            open.terminal.exitStatus > 0 && !open.isEnding -> message.setHint(R.string.ended)
            service.open.isEmpty() -> finishAndRemoveTask()
            else -> show(service.open.last())
        }
    }

    private fun follow(link: String) = start(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addCategory(Intent.CATEGORY_BROWSABLE))

    private fun start(other: Intent?) {
        runCatching { startActivity(other!!) }.onFailure { say(R.string.no_app) }
    }

    /** As the agent or the command line wrote it: from the project, or from `/`. Only one that other apps may have. */
    private fun file(open: Open, paths: List<String>): File? {
        val service = service ?: return null
        val folder = service.projects.folder(open.project)
        return paths.map { if (it.startsWith("/") || it.startsWith("~/")) service.debian.file(it) else File(folder, it) }
            .firstOrNull { it.isFile && Sharing.address(this, it) != null }
    }

    private fun offer(file: File, pane: Pane, place: Rect) = Popup(this).apply {
        add(getString(R.string.open_file, file.name)) { start(Sharing.view(this@MainActivity, file)) }
        add(R.string.share) { start(Sharing.send(this@MainActivity, file)) }
    }.show(pane.terminal, place)

    /** Which conversation is open there takes a moment to find out, and so does reading the picture. */
    private fun look(open: Open, name: String) {
        val projects = service?.projects ?: return
        thread {
            val picture = open.conversation()?.let { projects.picture(it, name) }?.let(PictureView::read)
            runOnUiThread { if (picture == null) say(R.string.no_picture) else PictureView.show(this, picture, name) }
        }
    }

    private fun say(text: Int) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    /** A tap is for writing. That is done in the terminal itself where it asks for something, as after Ctrl+R. */
    private fun write(pane: Pane) {
        activate(pane)
        val place = if (pane === upper && line.isCovered) message else pane.terminal
        place.requestFocus()
        getSystemService(InputMethodManager::class.java).showSoftInput(place, 0)
    }

    private inner class Touch(private val pane: Pane) : ViewClient {
        override fun onScale(scale: Float): Float {
            if (scale in 0.9f..1.1f) return scale
            useTextSize((textSize * if (scale > 1) 1.1f else 1 / 1.1f).coerceIn(sp(7f), sp(32f)))
            settings.edit().putFloat(TEXT_SIZE, textSize).apply()
            return 1f
        }

        override fun onSingleTapUp(e: MotionEvent?) {
            if (e == null || !pane.take(e)) write(pane)
        }

        /** Whoever writes wants to see where. */
        override fun onKeyDown(keyCode: Int, e: KeyEvent?, session: TerminalSession?): Boolean {
            if (e?.isSystem == false) pane.scroll.toEnd() // not for the volume
            return false
        }

        override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession?): Boolean {
            pane.scroll.toEnd()
            return false
        }

        override fun readControlKey() = keys.control.also {
            if (!it) return@also
            keys.control = false
            // Back to the message, unless the key has led to a question.
            pane.terminal.postDelayed({ if (pane === upper && line.isCovered) message.requestFocus() }, ANSWER_MS)
        }
    }

    private fun sp(size: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, resources.displayMetrics)

    private fun dp(size: Int) = (size * resources.displayMetrics.density).toInt()

    private companion object {
        const val TEXT_SIZE = "text size"
        const val WELCOMED = "welcomed"
        const val TOLD = "told that it was stopped"
        const val TOLD_AGAIN = "told that it was stopped although it may go on"
        const val PICK = 1
        const val ATTACHED = "attached"
        const val WRITING = "writing"
        const val SHARE = "share"
        const val LOWER = "lower"

        /** Lower than this, the field and the terminal have the window to themselves. */
        const val LOW_DP = 200

        /** Long enough for a program to have seen a key, or the new size of the window. */
        const val ANSWER_MS = 200L

        val SIDEWAYS = listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)
    }
}
