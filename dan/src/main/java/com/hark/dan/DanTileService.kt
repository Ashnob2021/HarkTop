package com.hark.dan

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * A Quick Settings tile: one tap connects with the saved settings or disconnects.
 * When the system still needs the VPN consent (first use, or after another VPN
 * took over), the tap opens DAN, which asks and then connects.
 */
class DanTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        render()
    }

    override fun onClick() {
        super.onClick()
        // Never toggle the VPN (and kill switch) from a locked phone.
        if (isLocked) { unlockAndRun { handleClick() }; return }
        handleClick()
    }

    private fun handleClick() {
        val phase = DanState.phase
        when {
            phase == Phase.STOPPING -> return
            !phase.isIdle -> try { DanVpnService.stop(this) } catch (_: Exception) { openApp(connect = false) }
            VpnService.prepare(this) != null -> openApp(connect = true)
            HopScanner.running -> openApp(connect = false)
            else -> {
                // The tile can only start what was already set up in the app; check it first.
                // Auto profile for this network first (a manual pick still holds).
                Profiles.pickForNetwork(this)
                val o = Prefs.load(this)
                val probe = com.hark.dan.core.CommandBuilder.build(
                    o, com.hark.dan.core.SessionEnv("127.0.0.2", 40000, "dan.toml", applicationInfo.nativeLibraryDir),
                )
                if (probe is com.hark.dan.core.BuildResult.Error) openApp(connect = true)
                else try {
                    DanVpnService.start(this)
                } catch (_: Exception) {
                    // A system that refuses a foreground start from here: let the app do it.
                    openApp(connect = true)
                }
            }
        }
        render()
    }

    private fun render() {
        val t = qsTile ?: return
        val phase = DanState.phase
        t.state = when {
            phase == Phase.CONNECTED -> Tile.STATE_ACTIVE
            phase.isIdle -> Tile.STATE_INACTIVE
            else -> Tile.STATE_ACTIVE
        }
        t.icon = Icon.createWithResource(this, R.drawable.ic_notify)
        t.label = getString(R.string.app_name)
        if (Build.VERSION.SDK_INT >= 29) {
            t.subtitle = getString(
                when (phase) {
                    Phase.IDLE -> R.string.status_idle
                    Phase.STARTING -> R.string.status_starting
                    Phase.CONNECTED -> R.string.status_connected
                    Phase.RECONNECTING -> R.string.status_reconnecting
                    Phase.BLOCKED -> R.string.status_blocked
                    Phase.STOPPING -> R.string.status_stopping
                    Phase.FAILED -> R.string.status_failed
                }
            )
        }
        t.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp(connect: Boolean) {
        if (connect) DanState.armTileConnect()
        val i = Intent(this, MainActivity::class.java)
            .setAction(if (connect) MainActivity.ACTION_CONNECT else Intent.ACTION_MAIN)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 2, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(i)
        }
    }
}
