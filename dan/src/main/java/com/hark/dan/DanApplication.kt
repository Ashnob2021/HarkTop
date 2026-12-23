package com.hark.dan

import android.app.Application
import android.content.ComponentName
import android.service.quicksettings.TileService

/** Keeps the Quick Settings tile in step with the session, whoever changed it. */
class DanApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        DanState.onPhaseChanged = {
            try {
                TileService.requestListeningState(this, ComponentName(this, DanTileService::class.java))
            } catch (_: Exception) {
                // The tile was never added, or the system refused: nothing to refresh.
            }
        }
    }
}
