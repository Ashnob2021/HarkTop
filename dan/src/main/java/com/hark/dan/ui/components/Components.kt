package com.hark.dan.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hark.dan.R
import com.hark.dan.ui.theme.DanColors

/** A layered surface with a hairline rim: the one container every section uses. */
@Composable
fun DanCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.verticalGradient(listOf(DanColors.SurfaceHigh, DanColors.Surface)))
            .border(1.dp, DanColors.Stroke, shape)
            .padding(padding),
        content = content,
    )
}

/** Title of a card, with an optional small icon tile and one-line subtitle. */
@Composable
fun CardHeader(title: String, subtitle: String? = null, icon: Int? = null, trailing: @Composable (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        if (icon != null) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(DanColors.Blue.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(icon), null, tint = DanColors.BlueLight, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = DanColors.Text)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = DanColors.Muted)
        }
        trailing?.invoke()
    }
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier, color: Color = DanColors.Muted) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = color, modifier = modifier.padding(top = 6.dp))
}

@Composable
fun FieldLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = DanColors.TextSecondary,
        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
    )
}

@Composable
fun Divider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 4.dp).heightIn(min = 1.dp, max = 1.dp).background(DanColors.Stroke))
}

enum class Tone(val color: Color) { Info(DanColors.BlueLight), Warn(DanColors.Amber), Danger(DanColors.Rose), Ok(DanColors.Emerald) }

/** A tinted note for things the user should not miss (a lock, a privacy trade-off, an error). */
@Composable
fun Notice(text: String, tone: Tone = Tone.Info, modifier: Modifier = Modifier, icon: Int = R.drawable.ic_shield) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tone.color.copy(alpha = 0.10f))
            .border(1.dp, tone.color.copy(alpha = 0.28f), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(painterResource(icon), null, tint = tone.color, modifier = Modifier.padding(top = 2.dp).size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = DanColors.TextSecondary)
    }
}

/** A whole-row switch: the title, an optional hint under it, and the switch at the end. */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    hint: String? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 10.dp)
            .alpha(if (enabled) 1f else 0.45f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = DanColors.Text)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = DanColors.Muted, modifier = Modifier.padding(top = 2.dp))
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = DanColors.Blue,
                uncheckedThumbColor = DanColors.Muted,
                uncheckedTrackColor = DanColors.SurfaceHighest,
                uncheckedBorderColor = DanColors.StrokeStrong,
            ),
        )
    }
}

/**
 * A setting with a fixed list of choices: one row showing the current choice, and a
 * bottom sheet of radio rows. Long, explained lists read far better there than in a
 * drop-down.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChoiceRow(
    label: String,
    choices: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    enabled: Boolean = true,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    FieldLabel(label)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(shape)
            .background(DanColors.Ink.copy(alpha = 0.55f))
            .border(1.dp, DanColors.Stroke, shape)
            .clickable(enabled = enabled, role = Role.DropdownList) { open = true }
            .padding(horizontal = 14.dp)
            .alpha(if (enabled) 1f else 0.45f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            choices.getOrElse(selected) { "" },
            style = MaterialTheme.typography.bodyMedium,
            color = DanColors.Text,
            modifier = Modifier.weight(1f),
        )
        Icon(painterResource(R.drawable.ic_chevron_down), null, tint = DanColors.Muted, modifier = Modifier.size(20.dp))
    }
    if (open) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { open = false },
            sheetState = sheet,
            containerColor = DanColors.SurfaceHigh,
            contentColor = DanColors.Text,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp),
            )
            LazyColumn(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
                itemsIndexed(choices) { i, c ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = i == selected, role = Role.RadioButton) { onSelect(i); open = false }
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = i == selected,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = DanColors.BlueLight, unselectedColor = DanColors.Faint),
                            modifier = Modifier.padding(12.dp),
                        )
                        Text(c, style = MaterialTheme.typography.bodyLarge, color = if (i == selected) DanColors.Text else DanColors.TextSecondary)
                    }
                }
            }
        }
    }
}

/**
 * A text setting. Technical values (addresses, flags, codes) are laid out left to
 * right and in a monospace face even inside the Persian (RTL) screen.
 */
@Composable
fun DanField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    enabled: Boolean = true,
    label: String? = null,
    technical: Boolean = true,
    singleLine: Boolean = true,
    minLines: Int = 1,
    uppercase: Boolean = false,
    numeric: Boolean = false,
    isError: Boolean = false,
) {
    if (label != null) FieldLabel(label)
    val face = if (technical) MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr)
    else MaterialTheme.typography.bodyMedium
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        enabled = enabled,
        singleLine = singleLine,
        minLines = minLines,
        isError = isError,
        textStyle = face,
        placeholder = { Text(placeholder, style = face, color = DanColors.Faint) },
        shape = RoundedCornerShape(14.dp),
        keyboardOptions = KeyboardOptions(
            autoCorrect = false,
            capitalization = if (uppercase) KeyboardCapitalization.Characters else KeyboardCapitalization.None,
            keyboardType = when { numeric -> KeyboardType.Number; technical -> KeyboardType.Uri; else -> KeyboardType.Text },
        ),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = DanColors.Ink.copy(alpha = 0.55f),
            unfocusedContainerColor = DanColors.Ink.copy(alpha = 0.55f),
            disabledContainerColor = DanColors.Ink.copy(alpha = 0.35f),
            focusedBorderColor = DanColors.BlueLight,
            unfocusedBorderColor = DanColors.Stroke,
            disabledBorderColor = DanColors.Stroke,
            cursorColor = DanColors.BlueLight,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Shows [content] with an expand/collapse animation, for options that apply only to some modes. */
@Composable
fun Reveal(visible: Boolean, content: @Composable ColumnScope.() -> Unit) {
    AnimatedVisibility(visible, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        Column(content = content)
    }
}

/** A small rounded status label with a dot. */
@Composable
fun StatusPill(text: String, color: Color, modifier: Modifier = Modifier) {
    val c by animateColorAsState(color, label = "pill")
    Row(
        modifier
            .clip(CircleShape)
            .background(c.copy(alpha = 0.13f))
            .border(1.dp, c.copy(alpha = 0.35f), CircleShape)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(c))
        Text(text, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = c)
    }
}

/** A quiet outlined action with an icon, for secondary actions inside cards. */
@Composable
fun GhostButton(text: String, icon: Int?, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, tint: Color = DanColors.BlueLight, height: Dp = 44.dp) {
    val shape = RoundedCornerShape(13.dp)
    Row(
        modifier
            .heightIn(min = height)
            .clip(shape)
            .background(tint.copy(alpha = 0.08f))
            .border(1.dp, tint.copy(alpha = 0.35f), shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp)
            .alpha(if (enabled) 1f else 0.45f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = tint)
    }
}

@Composable
fun rememberToggle(initial: Boolean = false) = remember { mutableStateOf(initial) }
