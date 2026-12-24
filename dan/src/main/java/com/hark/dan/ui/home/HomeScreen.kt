package com.hark.dan.ui.home

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hark.dan.Phase
import com.hark.dan.R
import com.hark.dan.Status
import com.hark.dan.Usage
import com.hark.dan.core.CoreOptions
import com.hark.dan.core.ExitLoc
import com.hark.dan.core.Mode
import com.hark.dan.core.PsiphonMode
import com.hark.dan.core.ScanMode
import com.hark.dan.core.TraceInfo
import com.hark.dan.core.Ping
import com.hark.dan.ui.PingState
import com.hark.dan.ui.components.DanCard
import com.hark.dan.ui.components.GhostButton
import com.hark.dan.ui.components.Notice
import com.hark.dan.ui.components.Tone
import com.hark.dan.ui.theme.DanColors
import com.hark.dan.ui.theme.tint
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun HomeScreen(
    status: Status,
    options: CoreOptions,
    usage: Usage.Totals,
    problem: String?,
    ping: PingState,
    onConnect: () -> Unit,
    onPing: () -> Unit,
    onResetUsage: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val phase = status.phase
    val compact = LocalConfiguration.current.screenHeightDp < 700
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(if (compact) 4.dp else 16.dp))
        ConnectOrb(
            phase = phase,
            actionLabel = stringResource(actionLabel(phase)),
            stateLabel = stringResource(titleOf(phase)),
            onClick = onConnect,
            size = if (compact) 200.dp else 236.dp,
        )
        Spacer(Modifier.height(6.dp))
        AnimatedContent(phase, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "title") { p ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    stringResource(titleOf(p)),
                    style = MaterialTheme.typography.headlineMedium,
                    color = if (p == Phase.IDLE) DanColors.Text else p.tint(),
                )
                Text(
                    stringResource(subOf(p)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = DanColors.Muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 2.dp, start = 12.dp, end = 12.dp),
                )
            }
        }
        if (phase == Phase.CONNECTED) {
            Spacer(Modifier.height(6.dp))
            // Forced LTR so the timer and the ping keep the same order in Persian and English.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Elapsed(status.connectedAt)
                    PingPill(ping, onPing)
                }
            }
        }

        // Why it failed, is blocked or is reconnecting.
        val detail = if (phase == Phase.FAILED || phase == Phase.BLOCKED || phase == Phase.RECONNECTING) status.detail else ""
        AnimatedVisibility(detail.isNotEmpty(), enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Notice(
                detail,
                tone = if (phase == Phase.RECONNECTING) Tone.Warn else Tone.Danger,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
        AnimatedVisibility(phase.isIdle && problem != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Notice(
                stringResource(R.string.settings_problem, problem.orEmpty()),
                tone = Tone.Warn,
                modifier = Modifier.padding(top = 16.dp).clickable(role = Role.Button, onClick = onOpenSettings),
            )
        }

        Spacer(Modifier.height(18.dp))
        AnimatedVisibility(phase == Phase.CONNECTED && status.exit != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            status.exit?.let { ExitCard(it) }
        }
        UsageCard(usage, onResetUsage)
        Spacer(Modifier.height(12.dp))
        ProfileCard(options, phase.isIdle, onOpenSettings)
    }
}

private fun actionLabel(p: Phase) = when (p) {
    Phase.IDLE, Phase.FAILED -> R.string.connect
    Phase.STARTING -> R.string.cancel
    else -> R.string.disconnect
}

fun titleOf(p: Phase) = when (p) {
    Phase.IDLE -> R.string.status_idle
    Phase.STARTING -> R.string.status_starting
    Phase.CONNECTED -> R.string.status_connected
    Phase.RECONNECTING -> R.string.status_reconnecting
    Phase.BLOCKED -> R.string.status_blocked
    Phase.STOPPING -> R.string.status_stopping
    Phase.FAILED -> R.string.status_failed
}

private fun subOf(p: Phase) = when (p) {
    Phase.IDLE -> R.string.sub_idle
    Phase.STARTING -> R.string.sub_starting
    Phase.CONNECTED -> R.string.sub_connected
    Phase.RECONNECTING -> R.string.sub_reconnecting
    Phase.BLOCKED -> R.string.sub_blocked
    Phase.STOPPING -> R.string.sub_stopping
    Phase.FAILED -> R.string.sub_failed
}

/** Wraps a value in Unicode first-strong isolates so it never reorders with the RTL text around it. */
private fun isolate(v: String) = "\u2068$v\u2069"

@Composable
private fun Elapsed(since: Long) {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(since) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(1000L - (now - since) % 1000L)
        }
    }
    val total = if (since == 0L) 0 else ((now - since) / 1000).coerceAtLeast(0)
    val txt = String.format(Locale.ROOT, "%02d:%02d:%02d", total / 3600, (total / 60) % 60, total % 60)
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(DanColors.Emerald.copy(alpha = 0.10f))
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_timer), null, tint = DanColors.Emerald, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            txt,
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr, letterSpacing = 1.sp),
            color = DanColors.Text,
        )
    }
}

/** Round trip through the tunnel. Tapping it tests again; it also tests once by itself after each connect. */
@Composable
private fun PingPill(ping: PingState, onPing: () -> Unit) {
    val color = when (ping) {
        is PingState.Done -> when (Ping.quality(ping.ms)) {
            Ping.Quality.GOOD -> DanColors.Emerald
            Ping.Quality.FAIR -> DanColors.Amber
            Ping.Quality.POOR -> DanColors.Rose
        }
        PingState.Failed -> DanColors.Rose
        else -> DanColors.Muted
    }
    val lit = if (ping is PingState.Done) Ping.bars(ping.ms) else 0
    val text = when (ping) {
        is PingState.Done -> Ping.label(ping.ms)
        PingState.Failed -> "— ms"
        PingState.Measuring -> "··· ms"
        PingState.Idle -> "ping"
    }
    val pulse = if (ping == PingState.Measuring) {
        rememberInfiniteTransition(label = "ping").animateFloat(
            0.35f, 1f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "pulse",
        ).value
    } else 1f
    val cd = stringResource(R.string.ping_cd, text)
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.10f))
            .border(1.dp, color.copy(alpha = 0.28f), RoundedCornerShape(50))
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.ping_retest), onClick = onPing)
            .semantics { contentDescription = cd }
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.height(16.dp).alpha(pulse), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            listOf(6, 9, 12, 16).forEachIndexed { i, h ->
                Box(
                    Modifier
                        .width(3.dp)
                        .height(h.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(if (i < lit) color else DanColors.Faint.copy(alpha = 0.5f)),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text,
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr),
            color = if (ping is PingState.Done || ping == PingState.Failed) color else DanColors.Muted,
        )
    }
}

private fun flag(cc: String): String {
    if (cc.length != 2 || !cc.all { it in 'A'..'Z' }) return ""
    val base = 0x1F1E6 - 'A'.code
    return String(Character.toChars(base + cc[0].code)) + String(Character.toChars(base + cc[1].code))
}

@Composable
private fun ExitCard(exit: TraceInfo) {
    var reveal by remember(exit.ip) { mutableStateOf(false) }
    val cc = exit.loc.uppercase(Locale.ROOT)
    val locale = LocalConfiguration.current.locales[0]
    val country = if (cc.length == 2) Locale("", cc).getDisplayCountry(locale).takeIf { it.isNotEmpty() && it != cc } else null
    DanCard(Modifier.padding(bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(flag(cc).ifEmpty { "🌐" }, fontSize = 34.sp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.info_exit), style = MaterialTheme.typography.labelMedium, color = DanColors.Muted)
                Text(
                    isolate(country ?: cc.ifEmpty { "—" }),
                    style = MaterialTheme.typography.titleLarge,
                    color = DanColors.Text,
                )
            }
            WarpBadge(exit.warp)
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat(stringResource(R.string.info_colo), exit.colo.ifEmpty { "—" }, R.drawable.ic_cloud, Modifier.weight(1f))
            Stat(
                stringResource(R.string.info_ip),
                if (reveal) exit.ip.ifEmpty { "—" } else stringResource(R.string.ip_hidden),
                R.drawable.ic_eye,
                Modifier
                    .weight(1.4f)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(role = Role.Button, onClickLabel = stringResource(R.string.ip_reveal_cd)) { reveal = !reveal },
            )
        }
    }
}

@Composable
private fun WarpBadge(warp: String) {
    val on = warp == "on" || warp == "plus"
    val color = if (on) DanColors.Emerald else DanColors.Amber
    Box(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            isolate("WARP ${warp.ifEmpty { "—" }}"),
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
            color = color,
        )
    }
}

@Composable
private fun Stat(label: String, value: String, icon: Int, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(DanColors.Ink.copy(alpha = 0.5f))
            .border(1.dp, DanColors.Stroke, RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null, tint = DanColors.Muted, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = DanColors.Muted, maxLines = 1)
        }
        Text(
            isolate(value),
            style = MaterialTheme.typography.titleSmall.copy(fontFamily = FontFamily.Monospace),
            color = DanColors.Text,
            maxLines = 1,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun UsageCard(u: Usage.Totals, onReset: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    DanCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_data), null, tint = DanColors.BlueLight, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.info_usage), style = MaterialTheme.typography.labelLarge, color = DanColors.Muted, modifier = Modifier.weight(1f))
            GhostButton(stringResource(R.string.usage_reset), null, { confirm = true }, height = 34.dp, tint = DanColors.Muted)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                isolate(Usage.format(u.total)),
                style = MaterialTheme.typography.headlineSmall,
                color = DanColors.Text,
                modifier = Modifier.weight(1f),
            )
            Flow("↓", Usage.format(u.rx), DanColors.Cyan)
            Spacer(Modifier.width(14.dp))
            Flow("↑", Usage.format(u.tx), DanColors.BlueLight)
        }
        // A proportion bar: download vs upload.
        val share = if (u.total > 0) u.rx.toFloat() / u.total else 0.5f
        Row(
            Modifier
                .padding(top = 12.dp)
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(DanColors.Ink),
        ) {
            if (u.total > 0) {
                Box(Modifier.weight(share.coerceIn(0.02f, 0.98f)).fillMaxSize().background(DanColors.Cyan))
                Box(Modifier.weight((1f - share).coerceIn(0.02f, 0.98f)).fillMaxSize().background(DanColors.Blue))
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.usage_reset_title)) },
            text = { Text(stringResource(R.string.usage_reset_text)) },
            confirmButton = { TextButton({ onReset(); confirm = false }) { Text(stringResource(R.string.usage_reset)) } },
            dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.cancel)) } },
            containerColor = DanColors.SurfaceHigh,
        )
    }
}

@Composable
private fun Flow(arrow: String, value: String, color: androidx.compose.ui.graphics.Color) {
    Text(
        isolate("$arrow $value"),
        style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr),
        color = color,
    )
}

/** What the next connect will use, at a glance; tapping it opens the settings. */
@Composable
private fun ProfileCard(o: CoreOptions, editable: Boolean, onOpen: () -> Unit) {
    val modes = stringArrayResource(R.array.modes)
    val scans = stringArrayResource(R.array.scans)
    val exits = stringArrayResource(R.array.exits)
    val psiphons = stringArrayResource(R.array.psiphons)
    val split = stringResource(R.string.profile_split)
    DanCard(Modifier.clip(RoundedCornerShape(22.dp)).clickable(role = Role.Button, onClick = onOpen)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_tune), null, tint = DanColors.BlueLight, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.profile_title), style = MaterialTheme.typography.labelLarge, color = DanColors.Muted, modifier = Modifier.weight(1f))
            Text(
                stringResource(if (editable) R.string.profile_edit else R.string.profile_locked),
                style = MaterialTheme.typography.labelMedium,
                color = if (editable) DanColors.BlueLight else DanColors.Faint,
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            modes[Mode.values().indexOf(o.mode)],
            style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Ltr),
            color = DanColors.Text,
        )
        val bits = buildList {
            add(scans[ScanMode.values().indexOf(o.scan)].substringBefore(" —"))
            if (o.exitLoc != ExitLoc.AUTO) add(exits[ExitLoc.values().indexOf(o.exitLoc)])
            if (o.psiphon != PsiphonMode.OFF) add(psiphons[PsiphonMode.values().indexOf(o.psiphon)].substringBefore(" ("))
            if (o.routing.hasDirect) add(split)
            if (o.peer.isNotBlank()) add(o.peer)
        }
        Text(bits.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = DanColors.Muted, modifier = Modifier.padding(top = 2.dp))
    }
}
