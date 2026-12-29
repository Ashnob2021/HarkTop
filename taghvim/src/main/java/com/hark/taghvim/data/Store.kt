package com.hark.taghvim.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

data class Note(val text: String)

/** User notes (per day) and settings, kept in SharedPreferences. */
class Store(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("taghvim", Context.MODE_PRIVATE)

    fun note(jdn: Long): Note? {
        val raw = prefs.getString("note_$jdn", null) ?: return null
        return runCatching { JSONObject(raw).let { Note(it.optString("t")) } }.getOrNull()
    }

    fun setNote(jdn: Long, note: Note?) {
        val e = prefs.edit()
        if (note == null || note.text.isBlank()) e.remove("note_$jdn")
        else e.putString("note_$jdn", JSONObject().put("t", note.text).toString())
        e.apply()
    }

    fun noteDays(): Set<Long> = prefs.all.keys.filter { it.startsWith("note_") }
        .mapNotNull { it.removePrefix("note_").toLongOrNull() }.toSet()

    /** MP variant: ongoing date notification. Default on; friend asked for it. */
    var showNotification: Boolean
        get() = prefs.getBoolean("date_notif", true)
        set(v) = prefs.edit().putBoolean("date_notif", v).apply()

    var showAncient: Boolean
        get() = prefs.getBoolean("ancient", false)
        set(v) = prefs.edit().putBoolean("ancient", v).apply()

    var showInternational: Boolean
        get() = prefs.getBoolean("intl", false)
        set(v) = prefs.edit().putBoolean("intl", v).apply()

    fun enabledSources(): Set<EventSource> = buildSet {
        add(EventSource.IRAN)
        if (showAncient) add(EventSource.ANCIENT)
        if (showInternational) add(EventSource.INTERNATIONAL)
    }
}

object Repo {
    @Volatile private var repo: EventRepository? = null

    fun get(context: Context): EventRepository {
        repo?.let { it.enabled = Store(context).enabledSources(); return it }
        synchronized(this) {
            val r = repo ?: EventRepository(
                context.applicationContext.assets.open("events.json").bufferedReader().use { it.readText() }
            ).also { repo = it }
            r.enabled = Store(context).enabledSources()
            return r
        }
    }
}
