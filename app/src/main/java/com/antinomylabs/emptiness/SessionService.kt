package com.antinomylabs.emptiness

import android.app.ActivityManager
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.os.Binder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.termux.terminal.TerminalSession
import kotlin.concurrent.thread

/** Keeps the open terminals running while the person looks at something else, and calls them when one is done. */
class SessionService : Service(), SessionClient {
    interface Viewer {
        fun sees(open: Open): Boolean
        fun onOutput(open: Open)
        fun onEnd(open: Open)

        /** It began or ended work, or a question, or has something new to read. */
        fun onChange(open: Open)

        /** Debian is there, or could not be set up. */
        fun onSetUp()
    }

    inner class Connection : Binder() {
        val service get() = this@SessionService
    }

    val debian by lazy { Debian(this) }
    val projects by lazy { Projects(this, debian.home) }
    lateinit var phone: Phone
        private set

    private val terminals = mutableListOf<Open>()
    val open: List<Open> get() = terminals

    /** The screen, while somebody looks at it. */
    var viewer: Viewer? = null
        set(value) {
            field = value
            awake.isAlone = value == null
            look()
        }

    /** What is open on the screen: a conversation, or a command line that has it for itself. */
    var shown: Open? = null

    /** The command line below the conversation. */
    var beside: Open? = null

    val clock = Clock()

    private val notices by lazy { Notices(this) }
    private val main = Handler(Looper.getMainLooper())
    private val connectivity by lazy { getSystemService(ConnectivityManager::class.java) }
    private val clipboard by lazy { getSystemService(ClipboardManager::class.java) }
    private val awake by lazy { Awake(this) { terminals } }
    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) =
            debian.useNameServers(properties.dnsServers)
    }

    override fun onBind(intent: Intent?) = Connection()

    override fun onCreate() {
        connectivity.registerDefaultNetworkCallback(network)
        phone = Phone(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            EXIT -> exit()
            REPLY -> reply(intent)
            CHOOSE -> choose(intent)
        }
        // A notification can be older than all that runs here.
        if (terminals.isEmpty()) stopSelf()
        return START_NOT_STICKY
    }

    /** Debian is being unpacked. */
    private var isSettingUp = false

    /** It is to be removed first. */
    private var resets = false

    /** Until then nothing can run. */
    val isReady get() = debian.installed && !isSettingUp && !resets

    /** Why Debian could not be set up. */
    var failure: String? = null
        private set

    /** Unpacks Debian, once nothing runs in an older one any more. */
    fun setUp() {
        if (isSettingUp || terminals.isNotEmpty()) return
        isSettingUp = true
        failure = null
        thread {
            val result = runCatching {
                if (resets) debian.uninstall()
                debian.install()
            }
            main.post {
                isSettingUp = false
                resets = false
                failure = result.exceptionOrNull()?.run { message ?: toString() }
                viewer?.onSetUp()
            }
        }
    }

    /** Ends all that runs, and unpacks Debian anew. The projects and what was said are kept. */
    fun reset() {
        resets = true
        terminals.toList().forEach(Open::end)
        setUp()
    }

    /** Ends all that runs, and takes the app off the screen. What was said is kept. */
    fun exit() {
        terminals.toList().forEach(Open::end)
        getSystemService(ActivityManager::class.java).appTasks.forEach { it.finishAndRemoveTask() }
    }

    /** What the person wrote into a notification. */
    private fun reply(intent: Intent) {
        val open = about(intent)
        val words = Notices.words(intent)
        if (open == null || open.asks || open.lists) return tell(getString(R.string.not_sent, words), open)
        open.write(words)
        open.send()
    }

    /** One of the answers in a notification. */
    private fun choose(intent: Intent) {
        val open = about(intent)
        val (question, key) = Notices.choice(intent)
        if (open?.answer(question, key) != true) tell(getString(R.string.not_sent, key.uppercase()), open)
    }

    /** The terminal that a notification was about, which is done with. It can be older than all that is open. */
    private fun about(tapped: Intent): Open? {
        val handle = tapped.getStringExtra(TERMINAL) ?: return null
        notices.remove(handle)
        return terminals.find { it.terminal.mHandle == handle }
    }

    override fun onDestroy() {
        phone.end()
        connectivity.unregisterNetworkCallback(network)
        awake.end()
    }

    /** Goes on with a conversation, or begins one in `project`. */
    fun openConversation(project: String, conversation: Conversation?): Open {
        val known = conversation?.let { wanted -> terminals.find { it.conversation() == wanted.id } }
        if (known != null) return known
        conversation?.let(projects::makeLast)
        return start(project, listOf("emptiness", "--yolo") + listOfNotNull(conversation?.let { "-c" }), conversation)
    }

    /** Not while it is open somewhere: Emptiness still writes to it then. Says whether it was deleted. */
    fun delete(conversation: Conversation, done: (Boolean) -> Unit) {
        val open = terminals.toList()
        thread {
            val isOpen = open.any { conversation.id in it.conversations() }
            if (!isOpen) projects.delete(conversation)
            main.post { done(!isOpen) }
        }
    }

    /** Ends all that runs in a project, and then deletes it. */
    fun delete(project: String, done: () -> Unit) {
        val ending = terminals.filter { it.project == project }
        ending.forEach(Open::end)
        val until = SystemClock.uptimeMillis() + ENDING_MS
        fun whenEnded() {
            if (ending.any { it in terminals } && SystemClock.uptimeMillis() < until) {
                main.postDelayed(::whenEnded, 100)
                return
            }
            thread {
                projects.delete(project)
                main.post(done)
            }
        }
        whenEnded()
    }

    /** The command line of a project. */
    fun openShell(project: String): Open =
        terminals.find { it.isShell && it.project == project } ?: start(project, listOf("bash", "-l"), null)

    private fun start(project: String, command: List<String>, conversation: Conversation?): Open {
        if (terminals.isEmpty()) {
            startForegroundService(Intent(this, SessionService::class.java))
            startForeground(1, notices.open())
            debian.useNameServers(connectivity.getLinkProperties(connectivity.activeNetwork)?.dnsServers.orEmpty())
        }
        projects.create(project) // it may have been deleted
        // The model works in one project. The person's own command line is there to move things between them, too.
        val isShell = command.first() == "bash"
        val only = if (isShell) null else projects.folder(project)
        val folder = conversation?.folder?.takeIf { debian.file(it).isDirectory } ?: projects.path(project)
        val start = debian.start(command, folder, projects.path(project), only, phone.name)
        return Open(project, isShell, start, filesDir, this, conversation).also(terminals::add)
    }

    private fun isSeen(open: Open) = viewer?.sees(open) == true

    /** Something else is on the screen now. */
    fun look() {
        for (open in terminals) {
            val looks = isSeen(open)
            open.watch(looks)
            if (!looks) continue
            open.isNews = false
            notices.remove(open)
        }
    }

    override fun onTitleChanged(session: TerminalSession) {
        find(session)?.let { if (it.onTitle()) viewer?.onChange(it) }
        look()
        stayAwake()
    }

    /** The phone may sleep when nothing is done, and the person has been told. */
    private fun stayAwake() {
        awake.onWork()
        clock.runs = terminals.any { it.works }
    }

    private fun find(session: TerminalSession) = terminals.find { it.terminal === session }

    override fun onBell(session: TerminalSession) {
        val open = find(session) ?: return
        if (open.isShell) return
        open.isNews = !isSeen(open)
        viewer?.onChange(open)
        // The title comes after the bell, and says whether it is a question.
        main.postDelayed({ answer(open) }, TITLE_MS)
    }

    /** Calls the person, with what Emptiness has said. */
    private fun answer(open: Open) {
        val asks = open.asks
        val question = open.question()
        thread {
            val id = open.conversation()
            val name = id?.let(projects::title).orEmpty().ifBlank { open.project }
            // Some phones show both in one line, and that is to have room for the answer.
            val title = if (name.length > LONGEST_TITLE) name.take(LONGEST_TITLE).trimEnd { it == ' ' || it.isHighSurrogate() } + "…" else name
            val said = runCatching { id?.takeIf { !asks }?.let { projects.answer(it, open.began) } }.getOrNull()
            val text = said ?: question?.text ?: getString(if (asks) R.string.asks else R.string.answered)
            main.post {
                if (!isSeen(open) && open in terminals) notices.answer(open, title, text, canReply = said != null, question)
            }
        }
    }

    /** The terminal in which a program runs. */
    fun startedBy(program: Int) = terminals.find { it.holds(Program(program)) }

    /** Something a command wants the person to know. A tap leads to its terminal, or to `view`. */
    fun tell(text: String, from: Open?, view: Intent? = null) = notices.tell(text, from, view)

    override fun onTextChanged(session: TerminalSession) {
        find(session)?.takeIf(::isSeen)?.let { viewer?.onOutput(it) }
    }

    override fun onSessionFinished(session: TerminalSession) {
        val open = find(session) ?: return
        terminals -= open
        notices.remove(open)
        if (open.failed && !isSeen(open)) tell(getString(R.string.broke_off), open)
        stayAwake()
        thread(block = Program::endLeft)
        if (resets) setUp()
        if (terminals.isEmpty()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        viewer?.onEnd(open)
    }

    override fun onCopyTextToClipboard(session: TerminalSession, text: String?) =
        clipboard.setPrimaryClip(ClipData.newPlainText(null, text))

    override fun onPasteTextFromClipboard(session: TerminalSession) {
        val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)
        if (!text.isNullOrEmpty()) session.emulator?.paste(text.toString())
    }

    companion object {
        /** The terminal to show, by its handle. */
        const val TERMINAL = "terminal"
        const val EXIT = "exit"
        const val REPLY = "reply"
        const val CHOOSE = "choose"
        private const val ENDING_MS = 5_000L
        private const val TITLE_MS = 300L
        private const val LONGEST_TITLE = 16
    }
}
