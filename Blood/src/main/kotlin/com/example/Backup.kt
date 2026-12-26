// Backup and restore of the settings. API keys are never included.
package com.example

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val KEY_PREFIX = "ai_key_"

fun backupText(context: Context): String {
    val values = JSONObject()
    context.getSharedPreferences("blood", Context.MODE_PRIVATE).all.forEach { (key, value) ->
        if (key.startsWith(KEY_PREFIX)) return@forEach
        val type = when (value) {
            is String -> "s"
            is Boolean -> "b"
            is Int -> "i"
            is Set<*> -> "set"
            else -> return@forEach
        }
        values.put(key, JSONObject().put("t", type).put("v", if (value is Set<*>) JSONArray(value.toList()) else value))
    }
    return JSONObject().put("blood_backup", 1).put("settings", values).toString()
}

/** Saves to Downloads and returns the file name, or null if that is not possible. */
fun saveBackup(context: Context, text: String): String? = try {
    if (Build.VERSION.SDK_INT < 29) null
    else {
        val name = "blood-backup-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())}.json"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/json")
        }
        val resolver = context.contentResolver
        resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)?.let { uri ->
            resolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }?.let { name }
        }
    }
} catch (e: Throwable) {
    BloodLog.error("Saving the backup", e)
    null
}

/** Returns false if the text is not a Blood backup; nothing is changed then. */
fun restoreBackup(context: Context, text: String): Boolean {
    val parsed = runCatching {
        val root = JSONObject(text.trim())
        check(root.getInt("blood_backup") == 1)
        val values = root.getJSONObject("settings")
        values.keys().asSequence().filter { !it.startsWith(KEY_PREFIX) }.map { key ->
            val o = values.getJSONObject(key)
            key to when (o.getString("t")) {
                "s" -> o.getString("v") as Any
                "b" -> o.getBoolean("v")
                "i" -> o.getInt("v")
                else -> o.getJSONArray("v").let { a -> List(a.length()) { a.getString(it) }.toSet() }
            }
        }.toList()
    }.getOrNull() ?: return false

    val settings = context.getSharedPreferences("blood", Context.MODE_PRIVATE)
    val edit = settings.edit()
    parsed.forEach { (key, value) ->
        // A backup made by someone else must not send your key to their server
        if (key == "ai_url_Custom" && value != settings.getString(key, "")) edit.remove("${KEY_PREFIX}Custom")
        when (value) {
            is String -> edit.putString(key, value)
            is Boolean -> edit.putBoolean(key, value)
            is Int -> edit.putInt(key, value)
            is Set<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
        }
    }
    edit.apply()
    return true
}
