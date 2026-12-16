package com.hark.dan.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Looper
import android.view.View
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.tabs.TabLayout
import com.hark.dan.DanState
import com.hark.dan.MainActivity
import com.hark.dan.Phase
import com.hark.dan.R
import com.hark.dan.core.TraceInfo
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.time.Duration

/**
 * Renders the main screens to PNG for review. Opt-in: excluded from the test task unless the
 * build is run with -Pdan.previews=/abs/output/dir (see dan/build.gradle.kts). Not a regression test.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [35])
class ScreenPreviews {
    private val out: String = System.getProperty("dan.previews") ?: ""

    @Before
    fun setUp() {
        assumeTrue("previews not requested", out.isNotEmpty())
        File(out).mkdirs()
        DanState.set(Phase.IDLE)
        DanState.clearLog()
        idle()
    }

    @After
    fun tearDown() {
        if (out.isNotEmpty()) { DanState.set(Phase.IDLE); idle() }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun launch(): MainActivity {
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        idle()
        return c.get()
    }

    private fun snap(a: MainActivity, name: String) {
        idle()
        val v: View = a.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val exit = TraceInfo(ip = "104.28.212.37", colo = "FRA", loc = "DE", warp = "on")

    private fun home(name: String, phase: Phase, detail: String = "", e: TraceInfo? = null, revealIp: Boolean = false, advanceMs: Long = 0) {
        val a = launch()
        DanState.set(phase, detail, e)
        idle()
        if (advanceMs > 0) { ShadowSystemClock.advanceBy(Duration.ofMillis(advanceMs)); idle() }
        if (revealIp) { a.findViewById<View>(R.id.ipRow).performClick(); idle() }
        snap(a, name)
    }

    private fun settings(name: String, tab: Int, phase: Phase = Phase.IDLE) {
        val a = launch()
        if (phase != Phase.IDLE) { DanState.set(phase, "", exit); idle() }
        a.findViewById<BottomNavigationView>(R.id.nav).selectedItemId = R.id.navSettings
        a.findViewById<TabLayout>(R.id.tabs).getTabAt(tab)!!.select()
        idle()
        snap(a, name)
    }

    @Test @Config(qualifiers = "fa-w411dp-h891dp-xxhdpi")
    fun homeIdleFa() = home("home_idle_fa", Phase.IDLE)

    @Test @Config(qualifiers = "fa-w411dp-h891dp-xxhdpi")
    fun homeConnectingFa() = home("home_connecting_fa", Phase.STARTING, advanceMs = 500)

    @Test @Config(qualifiers = "fa-w411dp-h891dp-xxhdpi")
    fun homeConnectedFa() = home("home_connected_fa", Phase.CONNECTED, e = exit, advanceMs = 754_000)

    @Test @Config(qualifiers = "fa-w411dp-h891dp-xxhdpi")
    fun homeConnectedIpFa() = home("home_connected_ip_shown_fa", Phase.CONNECTED, e = exit, revealIp = true, advanceMs = 3_725_000)

    @Test @Config(qualifiers = "fa-w411dp-h891dp-xxhdpi")
    fun homeReconnectingFa() {
        val a = ApplicationProvider.getApplicationContext<Context>()
        home("home_reconnecting_fa", Phase.RECONNECTING, a.getString(R.string.state_reconnecting_detail), advanceMs = 500)
    }

    @Test @Config(qualifiers = "fa-w411dp-h891dp-xxhdpi")
    fun homeBlockedFa() {
        val a = ApplicationProvider.getApplicationContext<Context>()
        home("home_blocked_fa", Phase.BLOCKED, a.getString(R.string.err_gave_up, "timeout"))
    }

    @Test @Config(qualifiers = "en-w411dp-h891dp-xxhdpi")
    fun homeIdleEn() = home("home_idle_en", Phase.IDLE)

    @Test @Config(qualifiers = "en-w411dp-h891dp-xxhdpi")
    fun homeConnectedEn() = home("home_connected_en", Phase.CONNECTED, e = exit, revealIp = true, advanceMs = 754_000)

    @Test @Config(qualifiers = "en-w411dp-h891dp-xxhdpi")
    fun homeFailedEn() {
        val a = ApplicationProvider.getApplicationContext<Context>()
        home("home_failed_en", Phase.FAILED, a.getString(R.string.err_core_exited, 1))
    }

    @Test @Config(qualifiers = "fa-w411dp-h891dp-xxhdpi")
    fun settingsFa() {
        listOf("connection", "routing", "exit", "hard_network", "security", "about").forEachIndexed { i, n ->
            settings("settings_${i + 1}_${n}_fa", i)
        }
    }

    @Test @Config(qualifiers = "fa-w411dp-h891dp-xxhdpi")
    fun settingsLockedFa() = settings("settings_locked_while_connected_fa", 0, Phase.CONNECTED)

    @Test @Config(qualifiers = "en-w411dp-h891dp-xxhdpi")
    fun settingsEn() {
        settings("settings_1_connection_en", 0)
        settings("settings_2_routing_en", 1)
        settings("settings_5_security_en", 4)
    }

    @Test @Config(qualifiers = "fa-w411dp-h891dp-xxhdpi")
    fun logFa() {
        listOf(
            "starting DAN 1.1: core v2.5.0, mode masque-h3",
            "[INFO] scan: balanced, 24 candidates",
            "[INFO] edge 162.159.198.1:443 handshake ok (via DE)",
            "[INFO] socks5 listening on 127.41.7.9:40213",
        ).forEach { DanState.log(it, fromDan = it.startsWith("starting")) }
        val a = launch()
        DanState.set(Phase.CONNECTED, "", exit)
        idle()
        a.findViewById<BottomNavigationView>(R.id.nav).selectedItemId = R.id.navLog
        snap(a, "log_fa")
    }

    /** The adaptive launcher icon under a circular and a squircle-ish mask, plus the themed (monochrome) layer. */
    @Test @Config(qualifiers = "xxxhdpi")
    fun launcherIcon() {
        val a = launch()
        val icon = ContextCompat.getDrawable(a, R.mipmap.ic_launcher) as AdaptiveIconDrawable
        val size = 432
        val sheet = Bitmap.createBitmap(size * 3 + 80, size + 40, Bitmap.Config.ARGB_8888)
        val c = Canvas(sheet)
        c.drawColor(Color.parseColor("#E5E7EB"))
        fun layer(x: Float, mask: Path, mono: Boolean) {
            val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val bc = Canvas(b)
            // Adaptive layers are 108dp with the visible 72dp in the middle: draw at 1.5x and crop.
            val ext = (size * 0.25f).toInt()
            if (mono) {
                bc.drawColor(Color.parseColor("#1E293B"))
                icon.monochrome!!.apply { setBounds(-ext, -ext, size + ext, size + ext); setTint(Color.parseColor("#BFDBFE")); draw(bc) }
            } else {
                icon.background.apply { setBounds(-ext, -ext, size + ext, size + ext); draw(bc) }
                icon.foreground.apply { setBounds(-ext, -ext, size + ext, size + ext); draw(bc) }
            }
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            val m = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val mc = Canvas(m)
            mc.drawPath(mask, p)
            p.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN)
            mc.drawBitmap(b, 0f, 0f, p)
            c.drawBitmap(m, x, 20f, null)
        }
        val circle = Path().apply { addCircle(size / 2f, size / 2f, size / 2f, Path.Direction.CW) }
        val rounded = Path().apply { addRoundRect(0f, 0f, size.toFloat(), size.toFloat(), size * 0.23f, size * 0.23f, Path.Direction.CW) }
        layer(20f, circle, false)
        layer(40f + size, rounded, false)
        layer(60f + size * 2, circle, true)
        File(out, "launcher_icon.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
