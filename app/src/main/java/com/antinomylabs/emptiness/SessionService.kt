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
import android.os.PowerManager
import android.os.SystemClock
import com.termux.terminal.TerminalSession
import java.io.File
import kotlin.concurrent.thread

/** Keeps the open terminals running while the person looks at something else, and calls them when one is done. */
class SessionService : Service(), SessionClient {
    interface Viewer {
        fun sees(open: Open): Boolean
        fun onOutput(open: Open)
        fun onEnd(open: Open)

        /** It began or ended work, or a question, or has something new to read. */
        fun onChange(open: Open)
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
    private val awake by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "emptiness:work")
            .apply { setReferenceCounted(false) }
    }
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
        return START_NOT_STICKY
    }

    /** Ends all that runs, and takes the app off the screen. What was said is kept. */
    fun exit() {
        terminals.toList().forEach(Open::end)
        getSystemService(ActivityManager::class.java).appTasks.forEach { it.finishAndRemoveTask() }
    }

    /** What the person wrote into a notification. */
    private fun reply(intent: Intent) {
        val open = terminals.find { it.terminal.mHandle == intent.getStringExtra(TERMINAL) }
        val words = Notices.words(intent)
        if (open == null || open.asks) return tell(getString(R.string.not_sent, words), open)
        open.write(words)
        open.send()
        notices.remove(open)
    }

    /** One of the answers in a notification. */
    private fun choose(intent: Intent) {
        val open = terminals.find { it.terminal.mHandle == intent.getStringExtra(TERMINAL) }
        val (question, key) = Notices.choice(intent)
        if (open?.answer(question, key) != true) return tell(getString(R.string.not_sent, key.uppercase()), open)
        notices.remove(open)
    }

    override fun onDestroy() {
        phone.end()
        connectivity.unregisterNetworkCallback(network)
        awake.release()
    }

    /** Goes on with a conversation, or begins one in `project`. */
    fun openConversation(project: String, conversation: Conversation?): Open {
        val known = conversation?.let { wanted -> terminals.find { it.conversation() == wanted.id } }
        if (known != null) return known
        conversation?.let(projects::makeLast)
        return start(project, isShell = false, listOf("emptiness", "--yolo") + listOfNotNull(conversation?.let { "-c" }))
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
        terminals.find { it.isShell && it.project == project } ?: start(project, isShell = true, listOf("bash", "-l"))

    private fun start(project: String, isShell: Boolean, command: List<String>): Open {
        if (terminals.isEmpty()) {
            startForegroundService(Intent(this, SessionService::class.java))
            startForeground(1, notices.open())
            debian.useNameServers(connectivity.getLinkProperties(connectivity.activeNetwork)?.dnsServers.orEmpty())
        }
        projects.create(project) // it may have been deleted
        // The model works in one project. The person's own command line is there to move things between them, too.
        val only = if (isShell) null else projects.folder(project)
        val start = debian.start(command, projects.path(project), only, phone.name)
        return Open(project, isShell, start, filesDir, this).also(terminals::add)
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
        val works = terminals.any { it.works }
        awake.acquire(if (works) LONGEST_WORK_MS else TELLING_MS)
        clock.runs = works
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
    fun startedBy(program: Int) = terminals.find { it.holds(File("/proc/$program")) }

    /** Something a command wants the person to know. A tap leads to its terminal, or to `view`. */
    fun tell(text: String, from: Open?, view: Intent? = null) = notices.tell(text, from, view)

    override fun onTextChanged(session: TerminalSession) {
        find(session)?.takeIf(::isSeen)?.let { viewer?.onOutput(it) }
    }

    override fun onSessionFinished(session: TerminalSession) {
        val open = find(session) ?: return
        terminals -= open
        notices.remove(open)
        stayAwake()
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
        private const val LONGEST_WORK_MS = 3 * 60 * 60 * 1000L
        private const val TELLING_MS = 10_000L
        private const val ENDING_MS = 5_000L
        private const val TITLE_MS = 300L
        private const val LONGEST_TITLE = 16
    }
}
