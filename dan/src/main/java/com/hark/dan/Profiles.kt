package com.hark.dan

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/** Which network a profile is picked for when automatic switching is on. */
enum class Trigger { OFF, WIFI, CELL;
    companion object { fun of(name: String?): Trigger = values().firstOrNull { it.name == name } ?: OFF }
}

data class Profile(val id: String, val name: String, val trigger: Trigger)

/** One physical network as [Profiles.currentNetwork] sees it. */
data class NetCandidate(val trigger: Trigger, val validated: Boolean, val captive: Boolean)

/** Pure decisions, unit-tested without Android. */
object ProfileLogic {
    /** Validated networks win (captive Wi-Fi must not beat working mobile data);
     *  with none validated, Wi-Fi is preferred as the usual default route. */
    fun chooseNetwork(candidates: List<NetCandidate>): Trigger? {
        val usable = candidates.filter { !it.captive }
        val pool = usable.filter { it.validated }.ifEmpty { usable }
        return when {
            pool.any { it.trigger == Trigger.WIFI } -> Trigger.WIFI
            pool.any { it.trigger == Trigger.CELL } -> Trigger.CELL
            else -> null
        }
    }

    /** Manual choice holds until the network kind changes; then auto resumes. */
    fun manualHolds(manualNet: String?, current: Trigger?): Boolean =
        manualNet != null && manualNet == (current?.name ?: "NONE")

    fun nameTaken(list: List<Profile>, name: String, exceptId: String?): Boolean =
        list.any { it.id != exceptId && it.name.trim().equals(name.trim(), ignoreCase = true) }
}

/**
 * Named connection profiles ("Home", "Mobile", ...). Each profile keeps its own
 * settings in its own SharedPreferences file, written by [Prefs] exactly as before
 * (sealed fields stay sealed). The first profile uses the old file "dan", so the
 * settings the user already has become that profile with no migration.
 */
object Profiles {
    const val MAIN = "main"
    private const val META = "dan_profiles"
    private const val K_LIST = "list"
    private const val K_ACTIVE = "active"
    private const val K_AUTO = "auto"
    private const val K_MANUAL_NET = "manual_net"

    /** Bumped on every change so screens and the service can react. */
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun fileOf(id: String): String = if (id == MAIN) "dan" else "dan_p_$id"

    private fun meta(ctx: Context) = ctx.getSharedPreferences(META, Context.MODE_PRIVATE)

    fun list(ctx: Context): List<Profile> {
        val raw = meta(ctx).getString(K_LIST, null)
        val parsed = raw?.lines()?.mapNotNull { line ->
            val p = line.split('\t')
            if (p.size < 3 || p[0].isBlank()) null else Profile(p[0], p[1], Trigger.of(p[2]))
        }.orEmpty()
        return if (parsed.any { it.id == MAIN }) parsed
        else listOf(Profile(MAIN, ctx.getString(R.string.profile_default_name), Trigger.OFF)) + parsed
    }

    private fun write(ctx: Context, items: List<Profile>) {
        val clean = items.joinToString("\n") { "${it.id}\t${it.name.replace('\t', ' ').replace('\n', ' ')}\t${it.trigger.name}" }
        meta(ctx).edit().putString(K_LIST, clean).commit()
        _revision.value++
    }

    fun activeId(ctx: Context): String {
        val id = meta(ctx).getString(K_ACTIVE, MAIN) ?: MAIN
        return if (list(ctx).any { it.id == id }) id else MAIN
    }

    fun active(ctx: Context): Profile = list(ctx).first { it.id == activeId(ctx) }

    /** [manual] = the user picked it: automatic switching then leaves it alone
     *  until the network kind changes (Wi-Fi <-> mobile data). */
    fun setActive(ctx: Context, id: String, manual: Boolean = false) {
        val e = meta(ctx).edit().putString(K_ACTIVE, id)
        if (manual) e.putString(K_MANUAL_NET, currentNetwork(ctx)?.name ?: "NONE")
        else e.remove(K_MANUAL_NET)
        e.commit()
        _revision.value++
    }

    fun manualOverride(ctx: Context): Boolean =
        autoSwitch(ctx) && ProfileLogic.manualHolds(meta(ctx).getString(K_MANUAL_NET, null), currentNetwork(ctx))

    fun autoSwitch(ctx: Context): Boolean = meta(ctx).getBoolean(K_AUTO, false)

    fun setAutoSwitch(ctx: Context, on: Boolean) {
        // The explicit toggle is the only thing that turns auto on/off, and it
        // clears any manual hold so the choice takes effect at once.
        meta(ctx).edit().putBoolean(K_AUTO, on).remove(K_MANUAL_NET).commit()
        _revision.value++
    }

    /** A new profile starting as a copy of [copyFrom] (sealed blobs copy as they are). */
    fun create(ctx: Context, name: String, copyFrom: String): Profile {
        val p = Profile(UUID.randomUUID().toString().take(8), name.trim().ifEmpty { "Profile" }, Trigger.OFF)
        val src = ctx.getSharedPreferences(fileOf(copyFrom), Context.MODE_PRIVATE).all
        val e = ctx.getSharedPreferences(fileOf(p.id), Context.MODE_PRIVATE).edit().clear()
        for ((k, v) in src) when (v) {
            is String -> e.putString(k, v)
            is Boolean -> e.putBoolean(k, v)
            is Int -> e.putInt(k, v)
            is Long -> e.putLong(k, v)
            is Float -> e.putFloat(k, v)
            is Set<*> -> e.putStringSet(k, v.filterIsInstance<String>().toSet())
        }
        e.commit()
        write(ctx, list(ctx) + p)
        return p
    }

    /** Renames and sets the trigger. One profile per network: a trigger taken from another profile is cleared there. */
    fun edit(ctx: Context, id: String, name: String, trigger: Trigger) {
        write(ctx, list(ctx).map {
            when {
                it.id == id -> it.copy(name = name.trim().ifEmpty { it.name }, trigger = trigger)
                trigger != Trigger.OFF && it.trigger == trigger -> it.copy(trigger = Trigger.OFF)
                else -> it
            }
        })
    }

    /** The first profile cannot be deleted; deleting the active one falls back to it. */
    fun delete(ctx: Context, id: String) {
        if (id == MAIN) return
        if (activeId(ctx) == id) meta(ctx).edit().putString(K_ACTIVE, MAIN).commit()
        write(ctx, list(ctx).filterNot { it.id == id })
        ctx.deleteSharedPreferences(fileOf(id))
    }

    /** The physical network in use now (never the VPN itself). Validated networks
     *  win, so captive Wi-Fi does not beat working mobile data. */
    fun currentNetwork(ctx: Context): Trigger? {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return null
        val candidates = mutableListOf<NetCandidate>()
        @Suppress("DEPRECATION")
        for (n in cm.allNetworks) {
            val c = cm.getNetworkCapabilities(n) ?: continue
            if (!c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) continue
            if (!c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
            val trigger = when {
                c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Trigger.WIFI
                c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Trigger.CELL
                else -> continue
            }
            candidates += NetCandidate(
                trigger,
                validated = c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
                captive = c.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL),
            )
        }
        return ProfileLogic.chooseNetwork(candidates)
    }

    /**
     * With automatic switching on, makes the profile set for the current network
     * the active one. Returns that profile when the active profile changed.
     */
    fun pickForNetwork(ctx: Context): Profile? {
        if (!autoSwitch(ctx)) return null
        val net = currentNetwork(ctx) ?: return null
        // A manual pick stands until the network kind changes.
        if (ProfileLogic.manualHolds(meta(ctx).getString(K_MANUAL_NET, null), net)) return null
        if (meta(ctx).contains(K_MANUAL_NET)) meta(ctx).edit().remove(K_MANUAL_NET).commit()
        val match = list(ctx).firstOrNull { it.trigger == net } ?: return null
        if (match.id == activeId(ctx)) return null
        setActive(ctx, match.id)
        return match
    }
}
