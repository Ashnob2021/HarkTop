package com.hark.taghvim.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** A day note; [reminderAt] is epoch millis for the MP reminder alarm, or null. */
data class Note(val text: String, val reminderAt: Long? = null)

/** User notes (per day) and settings, kept in SharedPreferences. */
class Store(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("taghvim", Context.MODE_PRIVATE)

    fun note(jdn: Long): Note? {
        val raw = prefs.getString("note_$jdn", null) ?: return null
        return runCatching { JSONObject(raw).let { Note(it.optString("t"), it.optLong("r", 0L).takeIf { r -> r > 0 }) } }.getOrNull()
    }

    fun setNote(jdn: Long, note: Note?) {
        val e = prefs.edit()
        if (note == null || note.text.isBlank()) e.remove("note_$jdn")
        else e.putString(
                "note_$jdn",
                JSONObject().put("t", note.text).apply { note.reminderAt?.let { put("r", it) } }.toString()
            )
        e.apply()
    }

    fun noteDays(): Set<Long> = prefs.all.keys.filter { it.startsWith("note_") }
        .mapNotNull { it.removePrefix("note_").toLongOrNull() }.toSet()

    /** MP variant: occasions added by hand, stored locally as JSON. */
    fun customOccasions(): List<CustomOccasion> {
        val raw = prefs.getString("custom_occasions", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                CustomOccasion(
                    id = o.optLong("id"),
                    title = o.optString("title"),
                    year = o.optInt("y"), month = o.optInt("m"), day = o.optInt("d"),
                    repeatYearly = o.optBoolean("repeat", true),
                    holiday = o.optBoolean("holiday", false),
                ).takeIf { it.title.isNotBlank() && it.month in 1..12 && it.day in 1..31 }
            }
        }.getOrDefault(emptyList())
    }

    fun setCustomOccasions(list: List<CustomOccasion>) {
        val arr = JSONArray()
        list.forEach { o ->
            arr.put(
                JSONObject().put("id", o.id).put("title", o.title)
                    .put("y", o.year).put("m", o.month).put("d", o.day)
                    .put("repeat", o.repeatYearly).put("holiday", o.holiday)
            )
        }
        prefs.edit().putString("custom_occasions", arr.toString()).apply()
    }

    /** MP variant: ongoing date notification. Default on; friend asked for it. */
    var showNotification: Boolean
        get() = prefs.getBoolean("date_notif", true)
        set(v) = prefs.edit().putBoolean("date_notif", v).apply()

    /** MP variant: theme mode 0=light, 1=dark, 2=auto (follow system). Default light: current look. */
    var themeMode: Int
        get() = prefs.getInt("theme_mode", 0).coerceIn(0, 2)
        set(v) = prefs.edit().putInt("theme_mode", v.coerceIn(0, 2)).apply()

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
        repo?.let { val st = Store(context); it.enabled = st.enabledSources(); it.customOccasions = st.customOccasions(); return it }
        synchronized(this) {
            val r = repo ?: EventRepository(
                context.applicationContext.assets.open("events.json").bufferedReader().use { it.readText() }
            ).also { repo = it }
            val st = Store(context); r.enabled = st.enabledSources(); r.customOccasions = st.customOccasions()
            return r
        }
    }
}
