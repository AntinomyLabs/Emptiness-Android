package com.antinomylabs.emptiness

import android.animation.ValueAnimator
import android.content.Context
import android.os.Environment
import android.os.PowerManager
import android.system.Os
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.nio.file.Files
import java.util.TimeZone

/** A program to start, with its arguments, the first of which is its name, and its environment. */
class Start(val program: String, val arguments: Array<String>, val environment: Array<String>)

/**
 * Debian in the app's own folder, and how programs are started in it.
 *
 * Android lets an app run only the programs it was installed with. proot is one of them. It starts the others itself,
 * shows them the folder of Debian as `/`, and lets them believe that they are root.
 */
class Debian(private val context: Context) {
    private val files = context.filesDir
    val system = File(files, "debian")

    /** What belongs to the person: their projects, the conversations, the sign-in. A reset leaves it alone. */
    val home = File(files, "home")

    val installed get() = system.isDirectory

    /** A file of Debian as the app sees it. Its `/sdcard` is that of the phone. */
    fun file(path: String): File = when {
        path.startsWith("~/") -> File(home, path.removePrefix("~/"))
        path.startsWith("/root/") -> File(home, path.removePrefix("/root/"))
        path.startsWith("/sdcard/") -> File(Environment.getExternalStorageDirectory(), path.removePrefix("/sdcard/"))
        else -> File(system, path)
    }

    /** Takes a while. Until it is complete, it does not count as installed. */
    fun install() {
        val unfinished = File(files, "debian.new")
        listOf(removed, unfinished).forEach(::remove)
        try {
            unfinished.mkdirs()
            unpack(unfinished)
            File(unfinished, "etc/hosts").writeText("127.0.0.1 localhost\n::1 localhost\n")
            File(unfinished, "etc/gitconfig").writeText(GIT)
            File(unfinished, "sdcard").mkdirs()
            if (!unfinished.renameTo(system)) throw IOException("$unfinished could not be renamed")
        } catch (e: IOException) {
            remove(unfinished) // the phone may be full
            throw e
        }
    }

    private fun unpack(to: File) {
        val log = File(context.cacheDir, "tar.log")
        val tar = ProcessBuilder("/system/bin/tar", "-x", "-z", "-o", "-C", to.path)
            .redirectErrorStream(true).redirectOutput(log).start()
        val sent = runCatching { context.assets.open("debian.tgz").use { from -> tar.outputStream.use(from::copyTo) } }
        if (tar.waitFor() != 0 || sent.isFailure) {
            throw IOException(log.readText().take(500).ifBlank { sent.exceptionOrNull()?.message })
        }
    }

    private val removed = File(files, "debian.old")

    /**
     * Puts the system aside, with everything that was installed in it. Nothing may run in it any more. The next `install`
     * removes it: what is only half there would count as installed when the phone ends the app meanwhile.
     */
    fun uninstall() {
        remove(removed)
        if (installed && !system.renameTo(removed)) throw IOException("$system could not be renamed")
    }

    /** Debian cannot ask Android for these, so it is told whenever they change. */
    fun useNameServers(servers: List<InetAddress>) {
        val lines = servers.filter { !it.isLinkLocalAddress }.map { "nameserver ${it.hostAddress}\n" }
        if (!installed || lines.isEmpty()) return
        val file = File(system, "etc/resolv.conf")
        runCatching {
            // Some packages make it a link to what a service would write, and none runs here.
            if (!file.canWrite() || Files.isSymbolicLink(file.toPath())) file.delete()
            file.writeText(lines.joinToString(""))
        }
    }

    /**
     * How to start `command` in a folder of a project. `only` is the project as the app knows it, when the command is to see
     * nothing of what lies beside it. `phone` is where the app listens.
     */
    fun start(command: List<String>, folder: String, project: String, only: File?, phone: String): Start {
        val programs = context.applicationInfo.nativeLibraryDir // another one after every update
        val temporary = File(files, "tmp").apply { mkdirs() }
        val libraries = File(files, "lib").apply { mkdirs() }
        // When the phone is full, or somebody has changed the system, the terminal says what is missing.
        runCatching {
            link("$programs/libtalloc.so", File(libraries, "libtalloc.so.2")) // the name proot looks for
            give("phone", File(system, "usr/local/bin/phone")).setExecutable(true)
            give("xdg-open", File(system, "usr/bin/xdg-open")).setExecutable(true)
            val narrow = File(system, "etc/fastfetch/config.jsonc")
            if (!narrow.exists()) give("fastfetch.jsonc", narrow)
            // Here Emptiness keeps files for /undo, with no settings but those in the store itself.
            val store = File(home, ".emptiness/files.git/config")
            if (!store.exists()) {
                store.parentFile?.mkdirs()
                store.writeText(GIT)
            }
        }

        val folders = listOf(
            "/dev", "/proc", "/sys",
            "$system/tmp:/dev/shm",
            "$system/usr/local/share/proc/stat:/proc/stat",
            "$system/usr/local/share/proc/loadavg:/proc/loadavg",
            "${Environment.getExternalStorageDirectory()}:/sdcard",
            "$home:/root",
            "$programs/libemptiness.so:/usr/local/bin/emptiness",
        ) + if (only == null) emptyList() else listOf(
            "$CLOSED:${File(project).parent}",
            "$only:$project!", // proot takes one `!` off the end, which could be one of the name
        )
        val inside = listOf(
            "HOME=/root",
            "USER=root",
            "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "LANG=C.UTF-8",
            "TZ=${TimeZone.getDefault().id}",
            "TERM=xterm-256color",
            "EDITOR=nano",
            "PROMPT_DIRTRIM=1", // a short prompt for a narrow screen
            "EMPTINESS_THEME=dark", // even where it is light, see Look
            "EMPTINESS_MOTION=" + if (mayMove()) "on" else "off",
            "EMPTINESS_PHONE=$phone",
            "WAYLAND_DISPLAY=", // Emptiness opens pages only where there is a screen. For other programs, empty is none
            "OMP_NUM_THREADS=4", // what nproc says, and with it how much is built at a time
        )
        val arguments = listOf("proot", "--kill-on-exit", "--link2symlink", "--root-id", "--rootfs=$system", "--cwd=$folder") +
            folders.map { "--bind=$it" } + listOf("/usr/bin/env", "-i") + inside + ownVariables() + command
        val environment = arrayOf(
            "LD_LIBRARY_PATH=$libraries:$programs",
            "PROOT_LOADER=$programs/libproot_loader.so",
            "PROOT_TMP_DIR=$temporary",
        )
        return Start("$programs/libproot.so", arguments.toTypedArray(), environment)
    }

    /** The first picture of Emptiness turns, which takes a sixth of a processor. Some want no motion, or to save power. */
    private fun mayMove() =
        ValueAnimator.areAnimatorsEnabled() && !context.getSystemService(PowerManager::class.java).isPowerSaveMode

    /** Puts a file of the app into the system, unless it is there already. */
    private fun give(name: String, to: File): File {
        val wanted = context.assets.open(name).use { it.readBytes() }
        if (to.isFile && to.readBytes().contentEquals(wanted)) return to
        to.parentFile?.mkdirs()
        to.delete()
        to.writeBytes(wanted)
        return to
    }

    private fun link(to: String, from: File) {
        if (runCatching { Os.readlink(from.path) }.getOrNull() == to) return
        from.delete()
        Os.symlink(to, from.path)
    }

    /** Variables the person wants programs to have, such as another server: a file with one `NAME=value` a line. */
    private fun ownVariables() =
        runCatching { File(home, "environment").readLines() }.getOrDefault(emptyList()).filter { Regex("""\w+=.*""").matches(it) }

    private companion object {
        /**
         * Git makes a hard link for everything it stores, which Android forbids. proot puts a file and two links in the
         * place of each, which is slow and breaks when the folder is moved. So git is to rename its files instead.
         */
        const val GIT = "[core]\n\tcreateObject = rename\n"

        /**
         * Shown in the place of what is to be hidden. Every phone has it, and an app can neither list it nor write to it.
         * With a folder of the app's own, proot would let commands write where the person never finds it.
         */
        const val CLOSED = "/data/app"
    }
}
