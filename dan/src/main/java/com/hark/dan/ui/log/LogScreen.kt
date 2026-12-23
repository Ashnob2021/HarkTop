package com.hark.dan.ui.log

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import com.hark.dan.R
import com.hark.dan.ui.components.DanField
import com.hark.dan.ui.components.GhostButton
import com.hark.dan.ui.components.Hint
import com.hark.dan.ui.theme.DanColors

private enum class Level(val color: Color) {
    Error(DanColors.Rose), Warn(DanColors.Amber), Dan(DanColors.Cyan), Command(DanColors.BlueLight), Plain(DanColors.TextSecondary)
}

private val ERR = Regex("\\b(error|failed|fatal|panic)\\b", RegexOption.IGNORE_CASE)
private val WARN = Regex("\\b(warn|warning|timeout|timed out|retry|retrying)\\b", RegexOption.IGNORE_CASE)

private fun levelOf(line: String): Level = when {
    line.contains("[DAN] $ ") -> Level.Command
    ERR.containsMatchIn(line) -> Level.Error
    WARN.containsMatchIn(line) -> Level.Warn
    line.contains("[DAN]") -> Level.Dan
    else -> Level.Plain
}

/**
 * The core's and DAN's own output. Lines are coloured by kind, the view follows
 * new lines until the user scrolls up (a button brings it back), and a filter
 * narrows it down. Copy masks identifying data (see Redactor).
 */
@Composable
fun LogScreen(lines: List<String>, onCopy: () -> Unit, onClear: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    val shown = remember(lines, query) {
        if (query.isBlank()) lines else lines.filter { it.contains(query.trim(), ignoreCase = true) }
    }
    val list = rememberLazyListState()
    val atEnd by remember {
        derivedStateOf {
            val info = list.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount == 0 || last >= info.totalItemsCount - 2
        }
    }
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(list.isScrollInProgress, atEnd) {
        if (list.isScrollInProgress) follow = atEnd
        else if (atEnd) follow = true
    }
    LaunchedEffect(shown.size) {
        if (follow && shown.isNotEmpty()) list.scrollToItem(shown.size - 1)
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.log_title), style = MaterialTheme.typography.titleLarge, color = DanColors.Text)
                Text(
                    stringResource(R.string.log_count, lines.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = DanColors.Muted,
                )
            }
            GhostButton(stringResource(R.string.log_copy), R.drawable.ic_copy, onCopy, enabled = lines.isNotEmpty(), height = 38.dp)
            Spacer(Modifier.width(8.dp))
            GhostButton(stringResource(R.string.log_clear), R.drawable.ic_delete, { confirmClear = true }, enabled = lines.isNotEmpty(), tint = DanColors.Rose, height = 38.dp)
        }
        Hint(stringResource(R.string.log_hint))
        Spacer(Modifier.padding(top = 4.dp))
        DanField(query, { query = it }, stringResource(R.string.log_filter), technical = false)
        Spacer(Modifier.padding(top = 10.dp))

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(bottom = 12.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(DanColors.Ink)
                .border(1.dp, DanColors.Stroke, RoundedCornerShape(18.dp)),
        ) {
            if (shown.isEmpty()) {
                Text(
                    stringResource(if (lines.isEmpty()) R.string.log_empty else R.string.log_no_match),
                    style = MaterialTheme.typography.bodySmall,
                    color = DanColors.Faint,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                )
            } else {
                // Log text is technical and English: always left to right.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    SelectionContainer {
                        LazyColumn(
                            state = list,
                            contentPadding = PaddingValues(12.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            itemsIndexed(shown, key = null) { _, line ->
                                Text(
                                    line,
                                    color = levelOf(line).color,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                    softWrap = true,
                                    style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                                    modifier = Modifier.padding(vertical = 1.dp),
                                )
                            }
                        }
                    }
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = !follow && shown.isNotEmpty(),
                enter = fadeIn() + scaleIn(),
                exit = fadeOut() + scaleOut(),
                modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
            ) {
                SmallFloatingActionButton(
                    onClick = { follow = true },
                    shape = CircleShape,
                    containerColor = DanColors.Blue,
                    contentColor = Color.White,
                ) {
                    Icon(painterResource(R.drawable.ic_chevron_down), stringResource(R.string.log_jump_end), Modifier.size(20.dp))
                }
            }
        }
    }
    LaunchedEffect(follow) { if (follow && shown.isNotEmpty()) list.scrollToItem(shown.size - 1) }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.log_clear_title)) },
            confirmButton = { TextButton({ onClear(); confirmClear = false }) { Text(stringResource(R.string.log_clear)) } },
            dismissButton = { TextButton({ confirmClear = false }) { Text(stringResource(R.string.cancel)) } },
            containerColor = DanColors.SurfaceHigh,
        )
    }
}
