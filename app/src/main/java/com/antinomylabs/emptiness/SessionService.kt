package com.antinomylabs.emptiness

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.os.Binder
import android.os.PowerManager
import com.termux.terminal.TerminalSession
import java.io.File

/** Keeps the open terminals running while the person looks at something else, and calls them when one is done. */
class SessionService : Service(), SessionClient {
    interface Viewer {
        fun onOutput()
        fun onEnd(open: Open)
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

    /** The terminal on the screen. */
    var shown: Open? = null
        set(value) {
            field = value
            look()
        }

    val clock = Clock()

    /** 1 and 2 are taken. */
    private var nextNotification = 3
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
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
        val quiet = NotificationChannel(OPEN, getString(R.string.channel_session), NotificationManager.IMPORTANCE_LOW)
        val loud = NotificationChannel(ANSWER, getString(R.string.channel_answers), NotificationManager.IMPORTANCE_DEFAULT)
        notifications.createNotificationChannels(listOf(quiet, loud))
        connectivity.registerDefaultNetworkCallback(network)
        phone = Phone(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == END) terminals.forEach(Open::end)
        return START_NOT_STICKY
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

    /** The command line of a project. */
    fun openShell(project: String): Open =
        terminals.find { it.isShell && it.project == project } ?: start(project, isShell = true, listOf("bash", "-l"))

    private fun start(project: String, isShell: Boolean, command: List<String>): Open {
        if (terminals.isEmpty()) {
            startForegroundService(Intent(this, SessionService::class.java))
            startForeground(1, openNotification())
            debian.useNameServers(connectivity.getLinkProperties(connectivity.activeNetwork)?.dnsServers.orEmpty())
        }
        projects.create(project) // it may have been deleted
        // The model works in one project. The person's own command line is there to move things between them, too.
        val only = if (isShell) null else projects.folder(project)
        val start = debian.start(command, projects.path(project), only, phone.name)
        return Open(project, isShell, start, filesDir, this).also(terminals::add)
    }

    private fun look() {
        for (open in terminals) {
            val looks = viewer != null && open === shown
            open.watch(looks)
            if (looks) notifications.cancel(open.terminal.mHandle, 2)
        }
    }

    override fun onTitleChanged(session: TerminalSession) = stayAwake()

    /** The phone may sleep when nothing is done. */
    private fun stayAwake() {
        val works = terminals.any { it.works }
        if (works) awake.acquire(LONGEST_WORK_MS) else awake.release()
        clock.runs = works
    }

    private fun find(session: TerminalSession) = terminals.find { it.terminal === session }

    override fun onBell(session: TerminalSession) {
        val open = find(session) ?: return
        if (open.isShell || viewer != null && open === shown) return
        val answered = Notification.Builder(this, ANSWER).setAutoCancel(true)
            .setContentTitle(getString(R.string.answered)).setContentText(open.project)
        notifications.notify(session.mHandle, 2, build(answered, session.mHandle))
    }

    /** The terminal in which a program runs. */
    fun startedBy(program: Int) = terminals.find { it.holds(File("/proc/$program")) }

    /** Something a command wants the person to know. A tap leads to its terminal, or to `view`. */
    fun tell(text: String, from: Open?, view: Intent? = null) {
        val told = Notification.Builder(this, ANSWER).setAutoCancel(true).setContentTitle(from?.project)
            .setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
        notifications.notify(nextNotification++, build(told, from?.terminal?.mHandle, view))
    }

    private fun openNotification(): Notification {
        val end = Intent(this, SessionService::class.java).setAction(END)
        val action = PendingIntent.getService(this, 0, end, PendingIntent.FLAG_IMMUTABLE)
        return build(
            Notification.Builder(this, OPEN).setContentTitle(getString(R.string.open))
                .addAction(Notification.Action.Builder(null, getString(R.string.end_all), action).build()),
        )
    }

    private fun build(notification: Notification.Builder, terminal: String? = null, view: Intent? = null): Notification {
        val screen = view ?: Intent(this, MainActivity::class.java).putExtra(TERMINAL, terminal)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        // A group of its own for each: in one that Android makes, a tap would not lead to the terminal.
        return notification.setSmallIcon(R.drawable.circle).setGroup(terminal ?: OPEN)
            .setContentIntent(PendingIntent.getActivity(this, terminal.hashCode(), screen, flags)).build()
    }

    override fun onTextChanged(session: TerminalSession) {
        if (session === shown?.terminal) viewer?.onOutput()
    }

    override fun onSessionFinished(session: TerminalSession) {
        val open = find(session) ?: return
        terminals -= open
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
        private const val OPEN = "open"
        private const val ANSWER = "answer"
        private const val END = "end"
        private const val LONGEST_WORK_MS = 3 * 60 * 60 * 1000L
    }
}
