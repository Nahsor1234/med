package com.example

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

private const val MAX_ENTRIES = 5000
private const val MAX_LENGTH = 12_000
private const val MAX_FILE = 2_000_000L

/** One entry. The text can still grow while an AI reply is arriving. */
class LogLine(val time: String, var message: String) {
    override fun toString() = "$time  $message"
}

/** Last 5000 entries, also written to a file so they survive a restart or crash. */
object StrictLog {
    private val lines = ArrayDeque<LogLine>()
    private val secrets = HashSet<String>()
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "strict-log").apply { isDaemon = true } }
    private var file: File? = null
    private var old: File? = null

    /** Goes up with every change, so an open log screen knows to redraw. */
    @Volatile
    var changes = 0
        private set

    fun init(context: Context) {
        try {
            val current = File(context.filesDir, "strict_search.log")
            val previous = File(context.filesDir, "strict_search_previous.log")
            if (current.exists()) {
                previous.delete()
                current.renameTo(previous)
            }
            file = current
            old = previous
        } catch (e: Throwable) {
            Log.w("StrictSearch", "No log file: ${e.message}")
        }
    }

    /** Text that must never appear in logs, such as API keys. */
    @Synchronized
    fun secret(value: String) {
        if (value.length >= 6) secrets.add(value)
    }

    private fun clean(message: String): String {
        var text = message
        secrets.forEach { text = text.replace(it, "***") }
        return text.take(MAX_LENGTH)
    }

    private fun push(message: String): LogLine {
        val time = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT).format(Date())
        val line = LogLine(time, clean(message))
        lines.addLast(line)
        while (lines.size > MAX_ENTRIES) lines.removeFirst()
        changes++
        return line
    }

    private fun save(line: String) {
        val target = file ?: return
        writer.execute {
            try {
                if (target.length() > MAX_FILE) target.writeText(text().takeLast(MAX_FILE.toInt() / 4))
                else target.appendText(line + "\n")
            } catch (e: Throwable) {
                Log.w("StrictSearch", "Log not saved: ${e.message}")
            }
        }
    }

    @Synchronized
    fun add(message: String) {
        val line = push(message)
        save(line.toString())
        Log.i("StrictSearch", line.message)
    }

    /** An error with where it happened. */
    fun error(message: String, e: Throwable) {
        val trace = Log.getStackTraceString(e).lines().take(25).joinToString("\n")
        add("$message ERROR ${e.javaClass.simpleName}: ${e.message?.take(300)}\n$trace")
    }

    /** An entry that grows piece by piece. Call [done] at the end. */
    class Live internal constructor(private val line: LogLine) {
        fun append(text: String) = synchronized(StrictLog) {
            if (line.message.length < MAX_LENGTH) line.message = clean(line.message + text)
            changes++
        }

        fun done() = synchronized(StrictLog) { save(line.toString()) }
    }

    @Synchronized
    fun live(start: String) = Live(push(start))

    @Synchronized
    fun entries(filter: String = "All", search: String = ""): List<String> =
        lines.filter { matchesLog(it.message, filter, search) }.map { it.toString() }

    @Synchronized
    fun text(): String = lines.joinToString("\n")

    /** The log of the last time the app ran. */
    fun previous(): String = try {
        old?.takeIf { it.exists() }?.readText().orEmpty()
    } catch (e: Throwable) {
        ""
    }

    @Synchronized
    fun clear() {
        lines.clear()
        changes++
        writer.execute {
            file?.delete()
            old?.delete()
        }
    }
}
