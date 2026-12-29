package com.hark.taghvim.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun T(
    text: String,
    size: TextUnit = 14.sp,
    weight: FontWeight = FontWeight.Normal,
    color: Color = Neu.text,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    lineHeight: TextUnit = TextUnit.Unspecified,
) = Text(
    text, modifier = modifier, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
    style = TextStyle(fontFamily = Vazir, fontSize = size, fontWeight = weight, color = color, lineHeight = lineHeight)
)

fun Modifier.tap(onClick: () -> Unit): Modifier = this.then(
    Modifier.clickable(interactionSource = MutableInteractionSource(), indication = null, onClick = onClick)
)

@Composable
fun CircleButton(label: String, size: Dp = 44.dp, color: Color = Neu.muted, textSize: TextUnit = 17.sp, onClick: () -> Unit) {
    Box(
        Modifier.size(size).raised(size / 2, 4.dp).clip(CircleShape).tap(onClick),
        contentAlignment = Alignment.Center
    ) { T(label, textSize, color = color) }
}

@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.inset(16.dp, 4.dp).padding(4.dp)) {
        options.forEachIndexed { i, o ->
            val on = i == selected
            Box(
                Modifier.weight(1f).height(36.dp)
                    .then(if (on) Modifier.raised(12.dp, 3.dp) else Modifier)
                    .clip(RoundedCornerShape(12.dp)).tap { onSelect(i) },
                contentAlignment = Alignment.Center
            ) { T(o, 13.sp, if (on) FontWeight.SemiBold else FontWeight.Normal, if (on) Neu.text else Neu.muted) }
        }
    }
}

@Composable
fun Toggle(on: Boolean, onChange: (Boolean) -> Unit) {
    Box(
        Modifier.width(52.dp).height(30.dp).inset(15.dp, 3.dp).clip(RoundedCornerShape(15.dp)).tap { onChange(!on) }
            .padding(5.dp),
        contentAlignment = if (on) Alignment.CenterStart else Alignment.CenterEnd
    ) {
        // In RTL, CenterStart is the right side: "on" sits right, like Persian switches.
        Box(
            Modifier.size(20.dp).raised(10.dp, 2.dp, if (on) Neu.accent else Neu.surface).clip(CircleShape)
        )
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    T(text, 13.5.sp, FontWeight.SemiBold, Neu.text2, modifier.padding(start = 26.dp, end = 26.dp, top = 20.dp, bottom = 8.dp))
}

@Composable
fun EventRow(
    badge: String,
    title: String,
    subtitle: String,
    holiday: Boolean,
    modifier: Modifier = Modifier,
    tag: String? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().raised(20.dp, 4.dp).clip(RoundedCornerShape(20.dp))
            .then(if (onClick != null) Modifier.tap(onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(44.dp).inset(13.dp, 3.dp), contentAlignment = Alignment.Center) {
            T(badge, 15.sp, FontWeight.Bold, if (holiday) Neu.accent else Neu.text2)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            T(title, 13.5.sp, FontWeight.SemiBold, maxLines = 2, lineHeight = 20.sp)
            if (subtitle.isNotEmpty()) T(subtitle, 11.5.sp, color = Neu.muted, maxLines = 1)
        }
        if (tag != null) {
            Spacer(Modifier.width(8.dp))
            Box(Modifier.inset(9.dp, 2.dp).padding(horizontal = 9.dp, vertical = 3.dp)) {
                T(tag, 10.5.sp, FontWeight.Medium, Neu.accent)
            }
        }
    }
}

@Suppress("unused")
@Composable
private fun keep() = remember { 0 }
