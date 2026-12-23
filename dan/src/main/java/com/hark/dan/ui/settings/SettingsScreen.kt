package com.hark.dan.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.hark.dan.R
import com.hark.dan.core.CoreOptions
import com.hark.dan.core.ExitLoc
import com.hark.dan.core.HandshakeVia
import com.hark.dan.core.Mode
import com.hark.dan.core.Nat64
import com.hark.dan.core.Noize
import com.hark.dan.core.Opener
import com.hark.dan.core.PsiphonMode
import com.hark.dan.core.ScanMode
import com.hark.dan.ui.HopScan
import com.hark.dan.ui.components.CardHeader
import com.hark.dan.ui.components.ChoiceRow
import com.hark.dan.ui.components.DanCard
import com.hark.dan.ui.components.DanField
import com.hark.dan.ui.components.Divider
import com.hark.dan.ui.components.GhostButton
import com.hark.dan.ui.components.Hint
import com.hark.dan.ui.components.Notice
import com.hark.dan.ui.components.Reveal
import com.hark.dan.ui.components.SwitchRow
import com.hark.dan.ui.components.Tone
import com.hark.dan.ui.theme.DanColors

private data class Section(val title: Int, val icon: Int)

private val SECTIONS = listOf(
    Section(R.string.tab_connection, R.drawable.ic_power),
    Section(R.string.tab_routing, R.drawable.ic_globe),
    Section(R.string.tab_exit, R.drawable.ic_open),
    Section(R.string.tab_hard, R.drawable.ic_tune),
    Section(R.string.tab_security, R.drawable.ic_shield),
    Section(R.string.tab_about, R.drawable.ic_notify),
)

/** The callbacks the settings need from the screen's state holder. */
class SettingsActions(
    val update: ((CoreOptions) -> CoreOptions) -> Unit,
    val savePeer: () -> Unit,
    val toggleHopScan: () -> Unit,
    val openVpnSettings: () -> Unit,
)

@Composable
fun SettingsScreen(
    o: CoreOptions,
    locked: Boolean,
    problem: String?,
    hopScan: HopScan,
    version: String,
    actions: SettingsActions,
) {
    var section by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(SECTIONS) { i, s -> SectionChip(stringResource(s.title), s.icon, i == section) { section = i } }
        }
        AnimatedContent(section, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "section") { sec ->
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AnimatedVisibility(locked && sec != 4 && sec != 5) {
                    Notice(stringResource(R.string.settings_locked), Tone.Info, icon = R.drawable.ic_shield)
                }
                AnimatedVisibility(!locked && problem != null && sec < 4) {
                    Notice(problem.orEmpty(), Tone.Warn)
                }
                val e = !locked
                when (sec) {
                    0 -> ConnectionSection(o, e, hopScan, actions)
                    1 -> RoutingSection(o, e, actions)
                    2 -> ExitSection(o, e, actions)
                    3 -> HardSection(o, e, actions)
                    4 -> SecuritySection(o, e, actions)
                    else -> AboutSection(version)
                }
            }
        }
    }
}

@Composable
private fun SectionChip(text: String, icon: Int, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) DanColors.Blue.copy(alpha = 0.20f) else DanColors.Surface
    val fg = if (selected) DanColors.Text else DanColors.Muted
    val stroke = if (selected) DanColors.BlueLight.copy(alpha = 0.6f) else DanColors.Stroke
    Row(
        Modifier
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, stroke, CircleShape)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, tint = if (selected) DanColors.BlueLight else DanColors.Faint, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(7.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = fg)
    }
}

@Composable
private fun ConnectionSection(o: CoreOptions, e: Boolean, hop: HopScan, a: SettingsActions) {
    DanCard {
        CardHeader(stringResource(R.string.tab_connection), stringResource(R.string.section_connection_sub), R.drawable.ic_power)
        ChoiceRow(stringResource(R.string.mode_label), stringArrayResource(R.array.modes).toList(), Mode.values().indexOf(o.mode), { i ->
            a.update { it.copy(mode = Mode.values()[i]) }
        }, e)
        Hint(stringArrayResource(R.array.mode_hints)[Mode.values().indexOf(o.mode)])

        Reveal(o.mode == Mode.WIW) {
            DanField(o.wiwOuter, { v -> a.update { it.copy(wiwOuter = v.trim()) } }, stringResource(R.string.wiw_hop_hint), e, stringResource(R.string.wiw_outer_label))
            DanField(o.wiwInner, { v -> a.update { it.copy(wiwInner = v.trim()) } }, stringResource(R.string.wiw_hop_hint), e, stringResource(R.string.wiw_inner_label))
            Spacer(Modifier.height(12.dp))
            val scanning = hop == HopScan.Running
            GhostButton(
                stringResource(if (scanning) R.string.scan_hops_stop else R.string.scan_hops),
                R.drawable.ic_globe,
                a.toggleHopScan,
                enabled = e || scanning,
                tint = if (scanning) DanColors.Amber else DanColors.BlueLight,
            )
            Hint(stringResource(R.string.wiw_hint))
        }
        Reveal(o.mode == Mode.MASQUE_H2) {
            Spacer(Modifier.height(8.dp))
            SwitchRow(stringResource(R.string.fragment_label), o.h2Fragment, { v -> a.update { it.copy(h2Fragment = v) } }, e)
        }
        Reveal(o.mode == Mode.GOOL) {
            ChoiceRow(stringResource(R.string.nat64_label), stringArrayResource(R.array.nat64s).toList(), Nat64.values().indexOf(o.nat64), { i ->
                a.update { it.copy(nat64 = Nat64.values()[i]) }
            }, e)
        }
        ChoiceRow(stringResource(R.string.scan_label), stringArrayResource(R.array.scans).toList(), ScanMode.values().indexOf(o.scan), { i ->
            a.update { it.copy(scan = ScanMode.values()[i]) }
        }, e)
    }

    val viaApplies = o.mode.usesHttp3 && o.psiphon == PsiphonMode.OFF
    DanCard {
        CardHeader(stringResource(R.string.handshake_title), stringResource(R.string.handshake_sub), R.drawable.ic_cloud)
        ChoiceRow(stringResource(R.string.handshake_label), stringArrayResource(R.array.handshakes).toList(), HandshakeVia.values().indexOf(o.handshakeVia), { i ->
            a.update { it.copy(handshakeVia = HandshakeVia.values()[i]) }
        }, e && viaApplies)
        Reveal(o.handshakeVia == HandshakeVia.CUSTOM && viaApplies) {
            Spacer(Modifier.height(10.dp))
            DanField(o.handshakeUrl, { v -> a.update { it.copy(handshakeUrl = v.trim()) } }, stringResource(R.string.handshake_url_hint), e)
        }
        Hint(stringResource(R.string.handshake_hint), color = if (viaApplies) DanColors.Muted else DanColors.Faint)
    }

    DanCard {
        CardHeader(stringResource(R.string.obfuscation_title), null, R.drawable.ic_shield)
        Reveal(o.mode.usesMasque) {
            DanField(o.masqueSni, { v -> a.update { it.copy(masqueSni = v.trim()) } }, stringResource(R.string.sni_hint), e, stringResource(R.string.sni_label))
        }
        ChoiceRow(stringResource(R.string.noize_label), stringArrayResource(R.array.noizes).toList(), Noize.values().indexOf(o.noize), { i ->
            a.update { it.copy(noize = Noize.values()[i]) }
        }, e)
        Spacer(Modifier.height(8.dp))
        SwitchRow(stringResource(R.string.quick_label), o.quickReconnect, { v -> a.update { it.copy(quickReconnect = v) } }, e)
    }
}

@Composable
private fun RoutingSection(o: CoreOptions, e: Boolean, a: SettingsActions) {
    val r = o.routing
    DanCard {
        CardHeader(stringResource(R.string.routing_title), stringResource(R.string.routing_sub), R.drawable.ic_globe)
        Hint(stringResource(R.string.routing_hint))
        Spacer(Modifier.height(6.dp))
        SwitchRow(stringResource(R.string.rt_ir_domains), r.directIrDomains, { v -> a.update { it.copy(routing = it.routing.copy(directIrDomains = v)) } }, e)
        Divider()
        SwitchRow(stringResource(R.string.rt_ir_sites), r.directIrSites, { v -> a.update { it.copy(routing = it.routing.copy(directIrSites = v)) } }, e)
        Divider()
        SwitchRow(stringResource(R.string.rt_ir_ips), r.directIrIps, { v -> a.update { it.copy(routing = it.routing.copy(directIrIps = v)) } }, e)
        Divider()
        SwitchRow(stringResource(R.string.rt_lan), r.directLan, { v -> a.update { it.copy(routing = it.routing.copy(directLan = v)) } }, e)
    }
    DanCard {
        CardHeader(stringResource(R.string.routing_lists_title), null, R.drawable.ic_tune)
        DanField(
            r.customDirect, { v -> a.update { it.copy(routing = it.routing.copy(customDirect = v)) } },
            stringResource(R.string.rt_direct_hint), e, stringResource(R.string.rt_direct_label), singleLine = false, minLines = 3,
        )
        DanField(
            r.customBlock, { v -> a.update { it.copy(routing = it.routing.copy(customBlock = v)) } },
            stringResource(R.string.rt_block_hint), e, stringResource(R.string.rt_block_label), singleLine = false, minLines = 3,
        )
        Hint(stringResource(R.string.rt_syntax_hint))
    }
    AnimatedVisibility(r.hasDirect) {
        Notice(stringResource(R.string.rt_warning), Tone.Warn)
    }
}

@Composable
private fun ExitSection(o: CoreOptions, e: Boolean, a: SettingsActions) {
    DanCard {
        CardHeader(stringResource(R.string.exit_loc_title), null, R.drawable.ic_open)
        ChoiceRow(stringResource(R.string.exit_loc_label), stringArrayResource(R.array.exits).toList(), ExitLoc.values().indexOf(o.exitLoc), { i ->
            a.update { it.copy(exitLoc = ExitLoc.values()[i]) }
        }, e && o.psiphon != PsiphonMode.ONLY)
        Reveal(o.exitLoc == ExitLoc.CUSTOM) {
            Spacer(Modifier.height(10.dp))
            DanField(o.exitLocCustom, { v -> a.update { it.copy(exitLocCustom = v) } }, stringResource(R.string.exit_loc_custom_hint), e, uppercase = true)
        }
        Hint(stringResource(R.string.exit_loc_hint))
    }
    DanCard {
        CardHeader(stringResource(R.string.psiphon_label), stringResource(R.string.psiphon_sub), R.drawable.ic_cloud)
        ChoiceRow(stringResource(R.string.psiphon_mode_label), stringArrayResource(R.array.psiphons).toList(), PsiphonMode.values().indexOf(o.psiphon), { i ->
            a.update { it.copy(psiphon = PsiphonMode.values()[i]) }
        }, e)
        Hint(stringResource(R.string.psiphon_hint))
        Reveal(o.psiphon != PsiphonMode.OFF) {
            DanField(
                o.psiphonRegion, { v -> a.update { it.copy(psiphonRegion = v.trim().uppercase().take(2)) } },
                "DE", e, stringResource(R.string.psiphon_region_label), uppercase = true,
            )
            Hint(stringResource(R.string.psiphon_region_hint))
        }
        val psiphonRuns = o.psiphon != PsiphonMode.OFF ||
            (o.mode.usesHttp3 && o.handshakeVia != HandshakeVia.OFF && o.handshakeVia != HandshakeVia.CUSTOM)
        Spacer(Modifier.height(8.dp))
        SwitchRow(
            stringResource(R.string.psiphon_cdn_label), o.psiphonCdn, { v -> a.update { it.copy(psiphonCdn = v) } }, e && psiphonRuns,
            hint = if (psiphonRuns) null else stringResource(R.string.psiphon_cdn_inactive),
        )
    }
}

@Composable
private fun HardSection(o: CoreOptions, e: Boolean, a: SettingsActions) {
    DanCard {
        CardHeader(stringResource(R.string.hard_title), stringResource(R.string.hard_sub), R.drawable.ic_tune)
        ChoiceRow(stringResource(R.string.opener_label), stringArrayResource(R.array.openers).toList(), Opener.values().indexOf(o.opener), { i ->
            a.update { it.copy(opener = Opener.values()[i]) }
        }, e && o.mode.usesHttp3 && o.psiphon != PsiphonMode.REVERSE)
        Hint(stringResource(R.string.opener_hint))
        Spacer(Modifier.height(8.dp))
        SwitchRow(
            stringResource(R.string.ech_label), o.ech, { v -> a.update { it.copy(ech = v) } }, e && o.mode.usesMasque,
            hint = stringResource(R.string.ech_hint),
        )
    }
    DanCard {
        CardHeader(stringResource(R.string.peer_label), null, R.drawable.ic_save)
        Spacer(Modifier.height(10.dp))
        DanField(o.peer, { v -> a.update { it.copy(peer = v.trim()) } }, stringResource(R.string.peer_hint), e && o.mode != Mode.WIW)
        Spacer(Modifier.height(10.dp))
        // Allowed while connected: it pins the gateway in use now for the next connect.
        GhostButton(stringResource(R.string.peer_save), R.drawable.ic_save, a.savePeer, enabled = o.mode != Mode.WIW)
        Hint(stringResource(R.string.peer_explain))
    }
    DanCard {
        CardHeader(stringResource(R.string.timeouts_title), null, R.drawable.ic_timer)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                DanField(o.startupSecs, { v -> a.update { it.copy(startupSecs = v.filter(Char::isDigit).take(3)) } }, "30", e, stringResource(R.string.startup_label), numeric = true)
            }
            Column(Modifier.weight(1f)) {
                DanField(o.validateSecs, { v -> a.update { it.copy(validateSecs = v.filter(Char::isDigit).take(3)) } }, "10", e, stringResource(R.string.validate_label), numeric = true)
            }
        }
        Hint(stringResource(R.string.timeouts_hint))
    }
    DanCard {
        CardHeader(stringResource(R.string.extra_label), null, R.drawable.ic_log)
        Spacer(Modifier.height(10.dp))
        DanField(o.extraFlags, { v -> a.update { it.copy(extraFlags = v) } }, stringResource(R.string.extra_hint), e, singleLine = false, minLines = 2)
        Hint(stringResource(R.string.extra_hint2))
    }
}

@Composable
private fun SecuritySection(o: CoreOptions, e: Boolean, a: SettingsActions) {
    DanCard {
        CardHeader(stringResource(R.string.security_title), null, R.drawable.ic_shield)
        Spacer(Modifier.height(6.dp))
        SwitchRow(stringResource(R.string.tls_verify_label), o.tlsVerify, { v -> a.update { it.copy(tlsVerify = v) } }, e, hint = stringResource(R.string.tls_verify_hint))
    }
    DanCard {
        CardHeader(stringResource(R.string.killswitch_title), stringResource(R.string.killswitch_sub), R.drawable.ic_power)
        Hint(stringResource(R.string.killswitch_hint), color = DanColors.TextSecondary)
        Spacer(Modifier.height(12.dp))
        GhostButton(stringResource(R.string.killswitch_button), R.drawable.ic_open, a.openVpnSettings)
    }
    DanCard {
        CardHeader(stringResource(R.string.privacy_title), null, R.drawable.ic_eye)
        Hint(stringResource(R.string.privacy_text))
    }
}

@Composable
private fun AboutSection(version: String) {
    val uri = LocalUriHandler.current
    DanCard {
        CardHeader(stringResource(R.string.about_title), stringResource(R.string.about_version, version), R.drawable.ic_shield)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.about_text), style = MaterialTheme.typography.bodySmall, color = DanColors.TextSecondary)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton(stringResource(R.string.about_source), R.drawable.ic_open, { uri.openUri("https://github.com/Ashnob2021/HarkTop/tree/main/dan") })
            GhostButton(stringResource(R.string.about_core), R.drawable.ic_open, { uri.openUri("https://github.com/CluvexStudio/Aether/tree/v2.5.0") })
        }
    }
    Text(
        "DAN $version · AGPL-3.0",
        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr),
        color = DanColors.Faint,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    )
}
