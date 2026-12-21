package com.antinomylabs.emptiness

import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ListView
import android.widget.TextView
import kotlin.concurrent.thread

/** A conversation or a command line in the list. One that was just begun is open, but has nothing to go on with yet. */
class Entry(val project: String, val conversation: Conversation?, val open: Open?)

/** The projects, and below each of them what was said in it. */
class Sidebar(private val list: ListView, private val actions: Actions) : BaseAdapter() {
    interface Actions {
        fun onEntry(entry: Entry)
        fun onEntryHeld(entry: Entry, row: View)
        fun onNew(project: String)
        fun onShell(project: String)
        fun onProjectHeld(project: String, row: View)
    }

    /** A project is its name. */
    private var rows = emptyList<Any>()
    private var shown: Open? = null

    init {
        list.adapter = this
    }

    /** Reads the conversations, which takes a moment when there are many. */
    fun refresh(service: SessionService) {
        val open = service.open.toList()
        thread {
            val found = rows(service.projects, open)
            list.post {
                rows = found
                shown = service.shown
                notifyDataSetChanged()
            }
        }
    }

    private fun rows(projects: Projects, open: List<Open>): List<Any> {
        val conversations = projects.conversations()
        val places = open.associateBy { it.conversation() ?: it }
        val begun = open.filter { terminal -> conversations.none { places[it.id] === terminal } }
        val order = conversations.map { it.project }.distinct()
        return projects.names().sortedBy { name -> order.indexOf(name).takeIf { it >= 0 } ?: order.size }.flatMap { project ->
            listOf(project) + begun.filter { it.project == project }.map { Entry(project, null, it) } +
                conversations.filter { it.project == project }.map { Entry(project, it, places[it.id]) }
        }
    }

    override fun getCount() = rows.size
    override fun getItem(position: Int) = rows[position]
    override fun getItemId(position: Int) = position.toLong()
    override fun getViewTypeCount() = 2
    override fun getItemViewType(position: Int) = if (rows[position] is Entry) 1 else 0

    override fun getView(position: Int, old: View?, parent: ViewGroup): View {
        val row = rows[position]
        val layout = if (row is Entry) R.layout.entry else R.layout.project
        val view = old ?: View.inflate(parent.context, layout, null)
        if (row is Entry) showEntry(view, row) else showProject(view, row as String)
        return view
    }

    private fun showProject(view: View, project: String) {
        view.findViewById<TextView>(R.id.name).run {
            text = project
            setOnLongClickListener { actions.onProjectHeld(project, view); true }
        }
        view.findViewById<View>(R.id.shell).setOnClickListener { actions.onShell(project) }
        view.findViewById<View>(R.id.add).setOnClickListener { actions.onNew(project) }
    }

    private fun showEntry(view: View, entry: Entry) {
        val words = view.context
        view.findViewById<TextView>(R.id.title).text = when {
            entry.open?.isShell == true -> words.getString(R.string.shell)
            else -> entry.conversation?.title.orEmpty().ifBlank { words.getString(R.string.new_conversation) }
        }
        val (sign, meaning) = sign(entry.open)
        view.findViewById<TextView>(R.id.sign).text = sign
        view.findViewById<TextView>(R.id.sign).contentDescription = meaning?.let(words::getString)
        view.findViewById<TextView>(R.id.used).text = entry.conversation?.takeIf { entry.open == null }?.let {
            DateUtils.getRelativeTimeSpanString(it.used, System.currentTimeMillis(), 0L, DateUtils.FORMAT_ABBREV_RELATIVE)
        }
        view.isActivated = entry.open != null && entry.open === shown
        view.setOnClickListener { actions.onEntry(entry) }
        view.setOnLongClickListener { actions.onEntryHeld(entry, view); true }
    }

    /** Those that Emptiness has in the title of the terminal, and a ring when it is only open. */
    private fun sign(open: Open?) = when {
        open == null -> "" to null
        open.asks -> "?" to R.string.asks
        open.works -> "●" to R.string.works
        else -> "○" to R.string.is_open
    }
}
