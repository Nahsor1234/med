package com.example

import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Last 500 log lines, kept in memory until the app is closed. */
object StrictLog {
    private val lines = ArrayDeque<String>()

    @Synchronized
    fun add(message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date())
        lines.addLast("$time  $message")
        while (lines.size > 500) lines.removeFirst()
        Log.i("StrictSearch", message)
    }

    @Synchronized
    fun clear() = lines.clear()

    @Synchronized
    fun text(): String = lines.joinToString("\n")
}

