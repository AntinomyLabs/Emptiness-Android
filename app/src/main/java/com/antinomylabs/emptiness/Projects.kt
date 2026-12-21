package com.antinomylabs.emptiness

import android.content.Context
import org.json.JSONObject
import java.io.File

/** What was said in a project, and can be gone on with in the folder where it began: the project, or one inside it. */
class Conversation(val id: String, val project: String, val folder: String, val title: String, val used: Long)

/**
 * A project is a folder, and the conversations in it share its files. Emptiness notes with each conversation which folder
 * it began in, so there is no list of projects to keep.
 */
class Projects(context: Context, home: File) {
    private val work = File(home, "work")
    private val sessions = File(home, ".emptiness/sessions")
    private val trace = File(home, ".emptiness/trace")
    private val keys = File(home, ".emptiness/auth.json")
    private val variables = File(home, "environment")

    /** What the model has to know about the phone. Emptiness points it to a file of this name in the project. */
    private val note = context.assets.open(NOTE).bufferedReader().use { it.readText() }

    init {
        // A newer app can do more. Where the person has written into the note, it is theirs, and stays.
        val given = File(context.filesDir, NOTE)
        val before = text(given)
        if (before != note) {
            val old = names().map { File(folder(it), NOTE) }.filter { before != null && text(it) == before }
            (old + given).forEach { runCatching { it.writeText(note) } }
        }
    }

    /** Null when it is not there, or a program has made something else of it. */
    private fun text(file: File) = runCatching { file.readText() }.getOrNull()

    /** Whether there is a sign-in, or a key among the variables of the person. The file of no sign-in is `{}`. */
    val isSignedIn get() = keys.length() > 2 || "_API_KEY=" in text(variables).orEmpty()

    /** Without those that proot could not show: it takes the colon for the end of the path. */
    fun names(): List<String> = work.listFiles().orEmpty().filter { it.isDirectory && ':' !in it.name }.map { it.name }

    fun folder(project: String) = File(work, project)

    /** Where Debian has it. */
    fun path(project: String) = "$WORK$project"

    /** Creates it if it is not there. Returns the name it got. */
    fun create(wanted: String): String {
        val name = wanted.trim().replace(Regex("""[/:\p{Cntrl}]"""), "-").trimStart('.').take(60).ifEmpty { FIRST }
        val folder = folder(name)
        if (folder.mkdirs()) runCatching { File(folder, NOTE).writeText(note) }
        return name
    }

    /** Whether it is what the app has written there, and nobody has changed it. */
    fun isNote(file: File) = file.name == NOTE && text(file) == note

    /** All of them, the last used one first. */
    fun conversations(): List<Conversation> = sessions.listFiles().orEmpty().mapNotNull { folder ->
        val used = transcript(folder.name).lastModified().takeIf { it > 0 } ?: return@mapNotNull null
        val about = about(folder.name)
        val path = about?.optString("cwd")?.takeIf { it.startsWith(WORK) } ?: return@mapNotNull null
        Conversation(folder.name, path.removePrefix(WORK).substringBefore('/'), path, title(folder.name, about), used)
    }.sortedByDescending { it.used }

    /** What the person calls a conversation, or its first words. Empty when nothing was said yet. */
    fun title(id: String): String = title(id, about(id))

    private fun title(id: String, about: JSONObject?) =
        text(name(id)) ?: about?.optString("title").orEmpty()

    private fun about(id: String) = runCatching { JSONObject(File(sessions, "$id/.state/meta.json").readText()) }.getOrNull()

    /** Gives it a name of the person's. Without one, it is called by its first words again. */
    fun rename(conversation: Conversation, name: String) {
        runCatching { if (name.isBlank()) name(conversation.id).delete() else name(conversation.id).writeText(name.trim()) }
    }

    /** What Emptiness said at the end of the work that began at `time`, without the signs for headings and the like. */
    fun answer(id: String, time: Long): String? {
        val file = transcript(id).takeIf { it.lastModified() >= time } ?: return null
        // Each message has a line of its own. Those before the last one can hold many megabytes of pictures.
        val line = file.useLines { lines -> lines.last { it.startsWith("{") } }
        val last = JSONObject(line).takeIf { it.getString("role") == "assistant" }
        val parts = last?.optJSONArray("content") ?: return null
        return List(parts.length(), parts::getJSONObject).filter { it.getString("type") == "text" }
            .joinToString("\n") { it.getString("text") }.replace(SIGNS, "").trim().ifEmpty { null }
    }

    /** Emptiness goes on with the conversation that was used last in a folder. Another one can be at work there meanwhile. */
    fun makeLast(conversation: Conversation) {
        transcript(conversation.id).setLastModified(System.currentTimeMillis() + START_MS)
    }

    fun delete(conversation: Conversation) =
        listOf(sessions, trace).forEach { remove(File(it, conversation.id)) }

    /** One that was sent in a conversation, or that a command made. Emptiness names them by their number. */
    fun picture(conversation: String, name: String): File? =
        File(sessions, "$conversation/images").listFiles().orEmpty().find { it.nameWithoutExtension == name }

    /** With its files and all that was said in it. Nothing may run in it any more. */
    fun delete(project: String) {
        conversations().filter { it.project == project }.forEach(::delete)
        remove(folder(project))
    }

    private fun transcript(id: String) = File(sessions, "$id/transcript.json")

    /** Not in the file that Emptiness has for its title: it writes that anew with every message. */
    private fun name(id: String) = File(sessions, "$id/name")

    companion object {
        /** The project that is there from the beginning. */
        const val FIRST = "general"
        private const val WORK = "/root/work/"
        private const val NOTE = "AGENTS.md"

        /** Longer than Emptiness takes to look for it. */
        private const val START_MS = 10_000L
        private val SIGNS = Regex("""\*\*|`|^#+ """, RegexOption.MULTILINE)
    }
}

/** Removes a folder. Neither program follows links, which could lead to the person's photos. */
fun remove(folder: File) {
    // Some programs take the right to write from their own folders.
    for (command in listOf(listOf("chmod", "-R", "u+rwX"), listOf("rm", "-rf"))) {
        if (folder.exists()) ProcessBuilder(command + folder.path).start().waitFor()
    }
}
