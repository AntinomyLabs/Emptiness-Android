package com.antinomylabs.emptiness

import android.content.Context
import org.json.JSONObject
import java.io.File

/** What was said in a project, and can be gone on with. */
class Conversation(val id: String, val project: String, val title: String, val used: Long)

/**
 * A project is a folder, and the conversations in it share its files. Emptiness notes with each conversation which folder
 * it began in, so there is no list of projects to keep.
 */
class Projects(context: Context, home: File) {
    private val work = File(home, "work")
    private val sessions = File(home, ".emptiness/sessions")
    private val trace = File(home, ".emptiness/trace")

    /** What the model has to know about the phone. Emptiness points it to a file of this name in the project. */
    private val note = context.assets.open(NOTE).bufferedReader().use { it.readText() }

    init {
        // A newer app can do more. Where the person has written into the note, it is theirs, and stays.
        val given = File(context.filesDir, NOTE)
        val before = given.takeIf { it.exists() }?.readText()
        if (before != note) {
            val old = names().map { File(folder(it), NOTE) }.filter { it.exists() && it.readText() == before }
            (old + given).forEach { it.writeText(note) }
        }
    }

    /** Without those that proot could not show: it takes the colon for the end of the path. */
    fun names(): List<String> = work.listFiles().orEmpty().filter { it.isDirectory && ':' !in it.name }.map { it.name }

    fun folder(project: String) = File(work, project)

    /** Where Debian has it. */
    fun path(project: String) = "$WORK$project"

    /** Creates it if it is not there. Returns the name it got. */
    fun create(wanted: String): String {
        val name = wanted.trim().replace(Regex("""[/:\p{Cntrl}]"""), "-").trimStart('.').take(60).ifEmpty { FIRST }
        val folder = folder(name)
        if (folder.mkdirs()) File(folder, NOTE).writeText(note)
        return name
    }

    /** All of them, the last used one first. */
    fun conversations(): List<Conversation> = sessions.listFiles().orEmpty().mapNotNull { folder ->
        val used = transcript(folder.name).lastModified().takeIf { it > 0 } ?: return@mapNotNull null
        val about = runCatching { JSONObject(File(folder, ".state/meta.json").readText()) }.getOrNull()
        val path = about?.optString("cwd")?.takeIf { it.startsWith(WORK) } ?: return@mapNotNull null
        Conversation(folder.name, path.removePrefix(WORK).substringBefore('/'), about.optString("title"), used)
    }.sortedByDescending { it.used }

    /** Emptiness goes on with the conversation that was used last in a project. */
    fun makeLast(conversation: Conversation) {
        transcript(conversation.id).setLastModified(System.currentTimeMillis())
    }

    fun delete(conversation: Conversation) =
        listOf(sessions, trace).forEach { remove(File(it, conversation.id)) }

    private fun transcript(id: String) = File(sessions, "$id/transcript.json")

    companion object {
        /** The project that is there from the beginning. */
        const val FIRST = "general"
        private const val WORK = "/root/work/"
        private const val NOTE = "AGENTS.md"
    }
}

/** Removes a folder. Neither program follows links, which could lead to the person's photos. */
fun remove(folder: File) {
    // Some programs take the right to write from their own folders.
    for (command in listOf(listOf("chmod", "-R", "u+rwX"), listOf("rm", "-rf"))) {
        if (folder.exists()) ProcessBuilder(command + folder.path).start().waitFor()
    }
}
