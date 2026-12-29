package com.hark.taghvim

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.hark.taghvim.data.Note
import com.hark.taghvim.data.Repo
import com.hark.taghvim.data.Store
import com.hark.taghvim.widget.WidgetArt
import io.github.persiancalendar.calendar.PersianDate
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-w393dp-h852dp-xxhdpi")
class Previews {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val out: String? = System.getProperty("tq.previews")
    private val today = PersianDate(1405, 10, 8).toJdn()

    private fun save(name: String, bmp: Bitmap) {
        File(out!!).mkdirs()
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun shoot(name: String, open: Long? = null) {
        assumeTrue(!out.isNullOrEmpty())
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        Store(ctx).setNote(PersianDate(1405, 10, 16).toJdn(), Note("مهمانی خانهٔ مامان، ساعت ۸ شب", true))
        compose.setContent { TaghvimApp(compose.activity, today, open) }
        compose.mainClock.advanceTimeBy(1500)
        compose.waitForIdle()
        val root = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        save(name, bmp)
    }

    @Test fun main() = shoot("1-main")
    @Test fun day() = shoot("2-day", PersianDate(1405, 10, 16).toJdn())

    @Test fun widgets() {
        assumeTrue(!out.isNullOrEmpty())
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val art = WidgetArt(ctx, 2.75f)
        save("3-widget-today", art.today(Repo.get(ctx), today, (300 * 2.75f).toInt(), (130 * 2.75f).toInt()))
        save("4-widget-month", art.month(Repo.get(ctx), today, (230 * 2.75f).toInt(), (230 * 2.75f).toInt()))
    }
}
