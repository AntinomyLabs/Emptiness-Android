package com.antinomylabs.emptiness

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build

/** The notifications. A tap on one leads to the terminal it is about. */
class Notices(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    /** 1 and 2 are taken. */
    private var next = 3

    init {
        val quiet = NotificationChannel(OPEN, context.getString(R.string.channel_session), NotificationManager.IMPORTANCE_LOW)
        val loud = NotificationChannel(ANSWER, context.getString(R.string.channel_answers), NotificationManager.IMPORTANCE_DEFAULT)
        manager.createNotificationChannels(listOf(quiet, loud))
    }

    /** The one that stays for as long as something is open. */
    fun open(): Notification {
        val exit = PendingIntent.getService(context, 0, toService(SessionService.EXIT), PendingIntent.FLAG_IMMUTABLE)
        return build(
            Notification.Builder(context, OPEN).setContentTitle(context.getString(R.string.open))
                .addAction(Notification.Action.Builder(null, context.getString(R.string.exit), exit).build()),
        )
    }

    /** Emptiness is done, or has a question. Only an answer can be replied to. */
    fun answer(open: Open, title: String, text: String, canReply: Boolean, question: Question?) {
        val notice = loud(title, text).setSubText(open.project)
        if (canReply) notice.addAction(reply(open))
        // Android shows no more than three, and to leave one out would not be fair.
        val answers = question?.answers.orEmpty().takeIf { it.size <= 3 }.orEmpty()
        answers.forEach { (key, words) -> notice.addAction(choice(open, text, key, words)) }
        manager.notify(open.terminal.mHandle, 2, build(notice, open))
    }

    /** The person has seen it, or it is no longer there. */
    fun remove(open: Open) = remove(open.terminal.mHandle)

    fun remove(terminal: String) = manager.cancel(terminal, 2)

    /** Something a command wants the person to know. A tap leads to `view`, if there is one. */
    fun tell(text: String, from: Open?, view: Intent?) =
        manager.notify(next++, build(loud(from?.project, text), from, view))

    private fun loud(title: String?, text: String) = Notification.Builder(context, ANSWER).setAutoCancel(true)
        .setContentTitle(title).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))

    private fun reply(open: Open): Notification.Action {
        val words = context.getString(R.string.reply)
        val intent = toService(SessionService.REPLY).putExtra(SessionService.TERMINAL, open.terminal.mHandle)
        // Android writes the words of the person into it.
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val sent = PendingIntent.getService(context, open.terminal.mHandle.hashCode(), intent, flags)
        return Notification.Action.Builder(null, words, sent)
            .addRemoteInput(RemoteInput.Builder(WORDS).setLabel(words).build())
            .setAllowGeneratedReplies(false)
            // What is sent is done, so a locked phone has to be unlocked first.
            .apply { if (Build.VERSION.SDK_INT >= 31) setAuthenticationRequired(true) }
            .build()
    }

    private fun choice(open: Open, question: String, key: Char, words: String): Notification.Action {
        val intent = toService(SessionService.CHOOSE).putExtra(SessionService.TERMINAL, open.terminal.mHandle)
            .putExtra(QUESTION, question).putExtra(KEY, key)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val sent = PendingIntent.getService(context, (open.terminal.mHandle + key).hashCode(), intent, flags)
        return Notification.Action.Builder(null, words, sent)
            .apply { if (Build.VERSION.SDK_INT >= 31) setAuthenticationRequired(true) }.build()
    }

    private fun toService(action: String) = Intent(context, SessionService::class.java).setAction(action)

    private fun build(notice: Notification.Builder, about: Open? = null, view: Intent? = null): Notification {
        val terminal = about?.terminal?.mHandle
        val screen = view ?: Intent(context, MainActivity::class.java).putExtra(SessionService.TERMINAL, terminal)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        // A group of its own for each: in one that Android makes, a tap would not lead to the terminal.
        return notice.setSmallIcon(R.drawable.circle).setGroup(terminal ?: OPEN)
            .setContentIntent(PendingIntent.getActivity(context, terminal.hashCode(), screen, flags)).build()
    }

    companion object {
        private const val OPEN = "open"
        private const val ANSWER = "answer"
        private const val WORDS = "words"
        private const val QUESTION = "question"
        private const val KEY = "key"

        /** The question, and the key for the answer that was tapped. */
        fun choice(tapped: Intent) = tapped.getStringExtra(QUESTION).orEmpty() to tapped.getCharExtra(KEY, ' ')

        /** What the person wrote into a notification. */
        fun words(reply: Intent): String =
            RemoteInput.getResultsFromIntent(reply)?.getCharSequence(WORDS)?.toString().orEmpty().trim()
    }
}
