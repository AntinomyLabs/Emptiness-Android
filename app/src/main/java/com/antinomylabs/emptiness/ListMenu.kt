package com.antinomylabs.emptiness

import android.app.Activity
import android.app.AlertDialog
import android.view.View
import android.widget.EditText

/**
 * What a long press in the list of projects offers, and what has to be asked before it is done. `leave` shows something of
 * another project, because without anything open the app would close.
 */
class ListMenu(
    private val activity: Activity,
    private val service: () -> SessionService?,
    private val refresh: () -> Unit,
    private val leave: (String) -> Unit,
) {
    fun show(entry: Entry, row: View) = Popup(activity).apply {
        entry.conversation?.let { one -> add(R.string.rename) { askForName(one) } }
        entry.open?.let { open -> add(R.string.end) { open.end() } }
        // While it is open, Emptiness still writes to it.
        if (entry.open == null && entry.conversation != null) add(R.string.delete) { askToDelete(entry.conversation) }
    }.show(row)

    fun show(project: String, row: View) {
        val names = service()?.projects?.names() ?: return
        // Something has to be there to show.
        if (names.size < 2) return activity.say(R.string.last_project)
        Popup(activity).apply { add(R.string.delete_project) { askToDelete(project) } }.show(row)
    }

    private fun askToDelete(project: String) {
        AlertDialog.Builder(activity).setTitle(activity.getString(R.string.delete_project_title, project))
            .setMessage(R.string.delete_project_text).setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                leave(project)
                service()?.delete(project, refresh)
            }.show()
    }

    private fun askToDelete(conversation: Conversation) {
        AlertDialog.Builder(activity).setTitle(R.string.delete_title).setMessage(R.string.delete_text)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                service()?.delete(conversation) { isDone ->
                    if (!isDone) activity.say(R.string.still_open)
                    refresh()
                }
            }.show()
    }

    private fun askForName(conversation: Conversation) =
        ask(R.string.rename, R.string.first_words, R.string.save, conversation.title) { name ->
            service()?.projects?.rename(conversation, name)
            refresh()
        }

    fun askForProject(action: (String) -> Unit) = ask(R.string.new_project, R.string.project_name, R.string.create) { name ->
        service()?.projects?.create(name)?.let(action)
    }

    private fun ask(title: Int, hint: Int, yes: Int, old: String = "", action: (String) -> Unit) {
        val view = activity.layoutInflater.inflate(R.layout.name, null)
        val name = view.findViewById<EditText>(R.id.name)
        name.setHint(hint)
        name.setText(old)
        name.selectAll()
        AlertDialog.Builder(activity).setTitle(title).setView(view).setNegativeButton(R.string.cancel, null)
            .setPositiveButton(yes) { _, _ -> action(name.text.toString()) }.show()
        name.requestFocus()
    }
}
