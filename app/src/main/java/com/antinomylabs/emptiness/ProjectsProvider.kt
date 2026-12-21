package com.antinomylabs.emptiness

import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Point
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException

/**
 * The projects in the phone's Files app, and in every app where the person chooses a file. Only the projects: the rest of
 * the home folder holds the sign-in. A document is named by its path from the home folder.
 */
class ProjectsProvider : DocumentsProvider() {
    private val home by lazy { File(context!!.filesDir, "home") }
    private val work by lazy { File(home, TOP) }
    private val projects by lazy { Projects(context!!, home) }

    override fun onCreate() = true

    override fun queryRoots(projection: Array<String>?): Cursor = MatrixCursor(projection ?: ROOT).apply {
        newRow().add(Root.COLUMN_ROOT_ID, TOP).add(Root.COLUMN_DOCUMENT_ID, TOP)
            .add(Root.COLUMN_TITLE, context!!.getString(R.string.name)).add(Root.COLUMN_ICON, R.mipmap.icon)
            .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE or Root.FLAG_SUPPORTS_IS_CHILD or Root.FLAG_LOCAL_ONLY)
    }

    override fun queryDocument(id: String, projection: Array<String>?): Cursor =
        MatrixCursor(projection ?: DOCUMENT).apply { include(file(id)) }

    override fun queryChildDocuments(parent: String, projection: Array<String>?, order: String?): Cursor {
        val folder = file(parent)
        // proot could not show a name with a colon to a project's programs. A link to `/root` leads nowhere here.
        val children = folder.listFiles().orEmpty().filter { it.exists() && isInside(it) && !(folder == work && ':' in it.name) }
        return MatrixCursor(projection ?: DOCUMENT).apply {
            children.forEach { include(it) }
            setNotificationUri(context!!.contentResolver, DocumentsContract.buildChildDocumentsUri(authority, parent))
        }
    }

    override fun openDocument(id: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor =
        // To open a pipe would never end.
        ParcelFileDescriptor.open(file(id).takeIf { it.isFile } ?: throw FileNotFoundException(id), ParcelFileDescriptor.parseMode(mode))

    /** The picture itself: the Files app makes it smaller. */
    override fun openDocumentThumbnail(id: String, size: Point?, signal: CancellationSignal?) =
        AssetFileDescriptor(openDocument(id, "r", signal), 0, AssetFileDescriptor.UNKNOWN_LENGTH)

    /** A folder among the projects is a project. */
    override fun createDocument(parent: String, kind: String, wanted: String): String {
        val folder = file(parent)
        val isFolder = kind == Document.MIME_TYPE_DIR
        if (folder == work) {
            if (!isFolder) throw UnsupportedOperationException("A file belongs in a project")
            return id(projects.folder(projects.create(wanted))).also { changed(parent) }
        }
        // Many files of a program have none, such as `Makefile`.
        val extension = if (kind in NAMELESS) null else MimeTypeMap.getSingleton().getExtensionFromMimeType(kind)
        val name = wanted.replace('/', '-').let { if (isFolder || extension == null || '.' in it) it else "$it.$extension" }
        // A project that is copied here can have a note of its own for the model.
        File(folder, name).takeIf(projects::isNote)?.let { return id(it) }
        val file = free(folder, name)
        if (!(if (isFolder) file.mkdir() else file.createNewFile())) throw FileNotFoundException("${file.name} cannot be made")
        changed(parent)
        return id(file)
    }

    override fun renameDocument(id: String, wanted: String): String {
        val file = changeable(id)
        if (wanted == file.name) return id
        val renamed = free(file.parentFile!!, wanted.replace('/', '-'))
        if (!file.renameTo(renamed)) throw FileNotFoundException("${file.name} cannot be renamed")
        changed(id(file.parentFile!!))
        return id(renamed)
    }

    override fun deleteDocument(id: String) {
        val file = changeable(id)
        if (file.isDirectory) remove(file) else file.delete()
        if (file.exists()) throw FileNotFoundException("${file.name} cannot be deleted")
        changed(id(file.parentFile!!))
    }

    /** An app that was given one folder may have what is in it, and not what a link there leads to. */
    override fun isChildDocument(parent: String, id: String) =
        runCatching { file(id).canonicalPath.startsWith(file(parent).canonicalPath + "/") }.getOrDefault(false)

    private fun MatrixCursor.include(file: File) {
        val isProject = file == work || file.parentFile == work
        var flags = if (file.isDirectory) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE
        // A project is deleted in the app, which first ends what runs in it.
        if (!isProject) flags = flags or Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME
        val kind = if (file.isDirectory) Document.MIME_TYPE_DIR else Sharing.kind(file)
        if (kind.startsWith("image/")) flags = flags or Document.FLAG_SUPPORTS_THUMBNAIL
        newRow().add(Document.COLUMN_DOCUMENT_ID, id(file))
            .add(Document.COLUMN_DISPLAY_NAME, if (file == work) context!!.getString(R.string.name) else file.name)
            .add(Document.COLUMN_MIME_TYPE, kind).add(Document.COLUMN_SIZE, file.length())
            .add(Document.COLUMN_LAST_MODIFIED, file.lastModified()).add(Document.COLUMN_FLAGS, flags)
    }

    private fun id(file: File) = file.path.removePrefix(home.path + "/")

    private fun file(id: String): File {
        val file = File(home, id)
        val steps = id.split('/')
        val isPath = steps.first() == TOP && steps.none { it.isEmpty() || it == "." || it == ".." }
        if (!isPath || !isInside(file) || file != work && !file.exists()) throw FileNotFoundException(id)
        return file
    }

    /** A link could lead out of the projects. The folder with all of them could be made one, too. */
    private fun isInside(file: File): Boolean {
        val top = home.canonicalPath + "/" + TOP
        return file.canonicalPath.let { it == top || it.startsWith("$top/") }
    }

    private fun changeable(id: String) = file(id).takeIf { it.parentFile != work && it != work }
        ?: throw UnsupportedOperationException("A project is deleted in the app")

    /** As the Files app names a copy: `name (1).txt`. */
    private fun free(folder: File, name: String): File {
        val stem = name.substringBeforeLast('.').takeIf { '.' in name && !name.startsWith('.') } ?: name
        val extension = name.removePrefix(stem)
        return generateSequence(1) { it + 1 }.map { File(folder, "$stem ($it)$extension") }
            .let { sequenceOf(File(folder, name)) + it }.first { !it.exists() }
    }

    private fun changed(parent: String) =
        context!!.contentResolver.notifyChange(DocumentsContract.buildChildDocumentsUri(authority, parent), null)

    private val authority get() = "${context!!.packageName}.projects"

    private companion object {
        const val TOP = "work"
        val NAMELESS = listOf("text/plain", "application/octet-stream")
        val ROOT = arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_ICON, Root.COLUMN_FLAGS)
        val DOCUMENT = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS,
        )
    }
}
