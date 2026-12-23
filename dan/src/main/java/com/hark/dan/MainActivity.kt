package com.hark.dan

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.hark.dan.ui.ConnectStep
import com.hark.dan.ui.DanApp
import com.hark.dan.ui.MainViewModel
import com.hark.dan.ui.theme.DanTheme

/**
 * Hosts the Compose UI and does the parts only an Activity can: the notification
 * permission, the system's VPN consent dialog and opening the VPN settings.
 * Everything else lives in [MainViewModel].
 */
class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) DanVpnService.start(this) else vm.say(getString(R.string.vpn_denied))
    }

    // Asked once before the first connect; the answer does not block connecting.
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { askVpn() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContent {
            DanTheme {
                DanApp(vm, versionName(), onConnect = ::onConnect, onOpenVpnSettings = ::openVpnSettings)
            }
        }
        // Started from the Quick Settings tile because VPN consent was still needed.
        if (savedInstanceState == null && intent?.action == ACTION_CONNECT && DanState.phase.isIdle && DanState.consumeTileConnect()) onConnect()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_CONNECT && DanState.phase.isIdle && DanState.consumeTileConnect()) onConnect()
    }

    override fun onStart() {
        super.onStart()
        DanState.screenWatching = true
    }

    override fun onStop() {
        DanState.screenWatching = false
        super.onStop()
    }

    private fun onConnect() {
        when (vm.onConnectPressed()) {
            ConnectStep.Stop -> DanVpnService.stop(this)
            ConnectStep.None -> {}
            ConnectStep.Start -> {
                if (Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS) else askVpn()
            }
        }
    }

    private fun askVpn() {
        val consent = VpnService.prepare(this)
        if (consent != null) vpnConsent.launch(consent) else DanVpnService.start(this)
    }

    private fun openVpnSettings() {
        try {
            startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
        }
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (_: Exception) {
        ""
    }

    companion object {
        const val ACTION_CONNECT = "com.hark.dan.CONNECT"
    }
}
