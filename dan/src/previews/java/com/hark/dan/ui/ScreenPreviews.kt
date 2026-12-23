package com.hark.dan.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import android.graphics.Canvas
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.hark.dan.DanState
import com.hark.dan.Phase
import com.hark.dan.core.TraceInfo
import com.hark.dan.ui.theme.DanTheme
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders the main screens to PNG for design review. Opt-in: compiled and run only when the
 * build gets -Pdan.previews=/abs/output/dir (see dan/build.gradle.kts). Not a regression test.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [35], qualifiers = "fa-w411dp-h891dp-xxhdpi")
class ScreenPreviews {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val out: String? = System.getProperty("dan.previews")

    @After fun reset() { DanState.set(Phase.IDLE) }

    private fun shoot(name: String, tab: Int, setup: () -> Unit = {}) {
        assumeTrue(!out.isNullOrEmpty())
        setup()
        val vm = MainViewModel(ApplicationProvider.getApplicationContext())
        compose.setContent { DanTheme { DanApp(vm, "2.0.1", {}, {}, initialTab = tab) } }
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(1500)
        val root = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        File(out!!).mkdirs()
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun homeIdle() = shoot("1-home-idle", 0)

    @Test fun homeConnecting() = shoot("2-home-connecting", 0) { DanState.set(Phase.STARTING, "") }

    @Test fun homeConnected() = shoot("3-home-connected", 0) {
        DanState.set(Phase.CONNECTED, "", TraceInfo("104.28.214.7", "FRA", "DE", "on"))
    }

    @Test fun homeBlocked() = shoot("4-home-blocked", 0) {
        DanState.set(Phase.BLOCKED, "هسته متوقف شد (کد 1). لاگ را ببینید.")
    }

    @Test fun settings() = shoot("5-settings", 1)

    @Test fun log() = shoot("6-log", 2) {
        DanState.log("kill switch on: VPN up with nothing attached, every app is blocked until the tunnel is verified", fromDan = true)
        DanState.log("$ libaether.so --config dan.toml --bind 127.44.9.12:41234 -4 --masque --h3 --scan balanced", fromDan = true)
        DanState.log("INFO scanning 128 cloudflare edges (balanced)")
        DanState.log("WARN handshake timed out on 162.159.198.2:443, retrying")
        DanState.log("INFO using cloudflare edge 162.159.198.1:443")
        DanState.log("trace through SOCKS ok: ip=104.28.214.7 colo=FRA loc=DE warp=on", fromDan = true)
        DanState.log("ERROR stream reset by peer")
    }
}
