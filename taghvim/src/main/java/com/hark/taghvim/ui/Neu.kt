package com.hark.taghvim.ui

import android.graphics.BlurMaskFilter
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hark.taghvim.R

object Neu {
    val bg = Color(0xFFE4E8EE)
    val text = Color(0xFF2B2F36)
    val text2 = Color(0xFF5A616B)
    val muted = Color(0xFF9AA1AB)
    val faint = Color(0xFFC3C8D0)
    val accent = Color(0xFFF0643A)
    val light = Color(0xFFFFFFFF)
    val dark = Color(0xFFB8BFCA)
    val line = Color(0xFFD3D8DF)
}

val Vazir = FontFamily(
    Font(R.font.vazir_light, FontWeight.Light),
    Font(R.font.vazir_regular, FontWeight.Normal),
    Font(R.font.vazir_medium, FontWeight.Medium),
    Font(R.font.vazir_semibold, FontWeight.SemiBold),
    Font(R.font.vazir_bold, FontWeight.Bold),
)

/** Soft raised surface: a dark shadow bottom-right and a light one top-left. */
fun Modifier.raised(radius: Dp, elevation: Dp = 7.dp, color: Color = Neu.bg): Modifier = drawBehind {
    val r = radius.toPx()
    val off = elevation.toPx()
    val blur = off * 2.2f
    drawIntoCanvas { canvas ->
        val p = Paint().also { it.isAntiAlias = true }
        val fp = p.asFrameworkPaint()
        if (blur > 0.5f) {
            fp.maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
            fp.color = Neu.dark.toArgb()
            canvas.drawRoundRect(off, off, size.width + off, size.height + off, r, r, p)
            fp.color = Neu.light.toArgb()
            canvas.drawRoundRect(-off, -off, size.width - off, size.height - off, r, r, p)
            fp.maskFilter = null
        }
        fp.color = color.toArgb()
        canvas.drawRoundRect(0f, 0f, size.width, size.height, r, r, p)
    }
}

/** Pressed-in surface: inner shadows on the top-left (dark) and bottom-right (light). */
fun Modifier.inset(radius: Dp, depth: Dp = 5.dp, color: Color = Neu.bg): Modifier = drawBehind {
    val r = radius.toPx()
    val d = depth.toPx()
    val blur = (d * 2f).coerceAtLeast(1f)
    val stroke = (d * 4f).coerceAtLeast(2f)
    val shape = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(r, r))) }
    drawIntoCanvas { canvas ->
        val p = Paint().also { it.isAntiAlias = true }
        p.color = color
        canvas.drawPath(shape, p)
        canvas.save()
        canvas.clipPath(shape)
        val s = Paint().also { it.isAntiAlias = true; it.style = PaintingStyle.Stroke; it.strokeWidth = stroke }
        val fs = s.asFrameworkPaint()
        fs.maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
        fs.color = Neu.dark.toArgb()
        canvas.drawRoundRect(-stroke / 2 + d, -stroke / 2 + d, size.width + stroke / 2 + d, size.height + stroke / 2 + d, r + stroke / 2, r + stroke / 2, s)
        fs.color = Neu.light.toArgb()
        canvas.drawRoundRect(-stroke / 2 - d, -stroke / 2 - d, size.width + stroke / 2 - d, size.height + stroke / 2 - d, r + stroke / 2, r + stroke / 2, s)
        canvas.restore()
    }
}

@Composable
fun NeuBox(
    modifier: Modifier = Modifier,
    radius: Dp = 20.dp,
    pressed: Boolean = false,
    elevation: Dp = 6.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val m = if (pressed) modifier.inset(radius, elevation * 0.8f) else modifier.raised(radius, elevation)
    Box(m.clip(RoundedCornerShape(radius)), content = content)
}

@Suppress("unused")
private val unusedOffset = Offset.Zero
