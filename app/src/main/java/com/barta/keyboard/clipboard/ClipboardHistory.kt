package com.barta.keyboard.clipboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One clipboard item. Sensitive items (passwords, OTPs from password managers) are shown masked. */
data class Clip(
    val id: Long,
    val text: String,
    val time: Long,
    val pinned: Boolean,
    val sensitive: Boolean,
)

/**
 * Local clipboard history. Stored only in the app's private files (excluded from backup) and
 * never synced. Sensitive items are kept in memory only and deleted after [SENSITIVE_KEEP_MS];
 * other unpinned items go after the time chosen in settings; pinned items stay until removed.
 */
class ClipboardHistory private constructor(context: Context) {

    private val file = File(context.filesDir, "clipboard.json")
    private val prefs = context.getSharedPreferences("barta_clipboard", Context.MODE_PRIVATE)
    private val items = mutableListOf<Clip>()
    private val listeners = mutableListOf<() -> Unit>()
    private var nextId = 1L

    init {
        load()
    }

    fun addListener(l: () -> Unit) {
        listeners += l
    }

    fun removeListener(l: () -> Unit) {
        listeners -= l
    }

    /** Items to show, newest first, after removing expired ones. */
    fun items(keepMs: Long, now: Long = System.currentTimeMillis()): List<Clip> {
        prune(keepMs, now)
        return items.sortedWith(compareByDescending<Clip> { it.pinned }.thenByDescending { it.time })
    }

    fun add(clip: ClipData?, now: Long = System.currentTimeMillis()) {
        if (clip == null || clip.itemCount == 0) return
        val text = clip.getItemAt(0).text?.toString() ?: return
        if (text.isBlank()) return
        // The same clip seen again (the keyboard reads the clipboard each time it opens), also
        // after the user removed it from the history.
        val hash = text.hashCode()
        if (prefs.getInt(LAST_SEEN, 0) == hash && prefs.contains(LAST_SEEN)) return
        prefs.edit().putInt(LAST_SEEN, hash).apply()
        val sensitive = isSensitive(clip.description)
        val old = items.firstOrNull { it.text == text }
        if (old != null) items.remove(old)
        items += Clip(nextId++, text, now, pinned = old?.pinned == true, sensitive = sensitive)
        // Keep the list small: at most MAX_UNPINNED unpinned items.
        val unpinned = items.filter { !it.pinned }.sortedByDescending { it.time }
        if (unpinned.size > MAX_UNPINNED) items.removeAll(unpinned.drop(MAX_UNPINNED).toSet())
        changed()
    }

    fun setPinned(id: Long, pinned: Boolean) {
        val i = items.indexOfFirst { it.id == id }
        if (i < 0) return
        items[i] = items[i].copy(pinned = pinned)
        changed()
    }

    fun delete(id: Long) {
        if (items.removeAll { it.id == id }) changed()
    }

    fun clearUnpinned() {
        if (items.removeAll { !it.pinned }) changed()
    }

    /** Removes expired items. Returns true when something was removed. */
    fun prune(keepMs: Long, now: Long = System.currentTimeMillis()): Boolean {
        val removed = items.removeAll { clip ->
            when {
                clip.sensitive -> now - clip.time > SENSITIVE_KEEP_MS
                clip.pinned -> false
                keepMs <= 0 -> false
                else -> now - clip.time > keepMs
            }
        }
        if (removed) changed()
        return removed
    }

    fun isSensitive(description: ClipDescription?): Boolean {
        val extras = description?.extras ?: return false
        val key = if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE"
        return extras.getBoolean(key, false)
    }

    private fun changed() {
        save()
        listeners.toList().forEach { it() }
    }

    private fun load() {
        if (!file.exists()) return
        runCatching {
            val arr = JSONArray(file.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val clip = Clip(
                    id = o.getLong("id"),
                    text = o.getString("text"),
                    time = o.getLong("time"),
                    pinned = o.optBoolean("pinned"),
                    sensitive = o.optBoolean("sensitive"),
                )
                items += clip
                nextId = maxOf(nextId, clip.id + 1)
            }
        }
    }

    /** Sensitive items stay in memory only, never on disk. */
    private fun save() {
        val arr = JSONArray()
        items.filter { !it.sensitive }.forEach { c ->
            arr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("text", c.text)
                    .put("time", c.time)
                    .put("pinned", c.pinned)
                    .put("sensitive", c.sensitive),
            )
        }
        runCatching { file.writeText(arr.toString()) }
    }

    companion object {
        const val SENSITIVE_KEEP_MS = 60_000L
        private const val MAX_UNPINNED = 60
        private const val LAST_SEEN = "last_seen_hash"

        @Volatile
        private var instance: ClipboardHistory? = null

        fun get(context: Context): ClipboardHistory =
            instance ?: synchronized(this) {
                instance ?: ClipboardHistory(context.applicationContext).also { instance = it }
            }
    }
}
