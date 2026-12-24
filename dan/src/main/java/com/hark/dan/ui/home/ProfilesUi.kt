package com.hark.dan.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hark.dan.Profile
import com.hark.dan.Profiles
import com.hark.dan.R
import com.hark.dan.Trigger
import com.hark.dan.core.CoreOptions
import com.hark.dan.core.ExitLoc
import com.hark.dan.core.Mode
import com.hark.dan.core.PsiphonMode
import com.hark.dan.core.ScanMode
import com.hark.dan.ui.ProfileState
import com.hark.dan.ui.components.DanCard
import com.hark.dan.ui.components.DanField
import com.hark.dan.ui.components.GhostButton
import com.hark.dan.ui.components.Hint
import com.hark.dan.ui.components.SwitchRow
import com.hark.dan.ui.theme.DanColors

/** What the profile card and its sheet can ask the view model to do. */
class ProfileActions(
    val select: (String) -> Unit,
    val create: (String, Trigger) -> Unit,
    val edit: (String, String, Trigger) -> Unit,
    val delete: (String) -> Unit,
    val setAuto: (Boolean) -> Unit,
)

private fun Trigger.icon(): Int? = when (this) {
    Trigger.WIFI -> R.drawable.ic_wifi
    Trigger.CELL -> R.drawable.ic_cell
    Trigger.OFF -> null
}

/**
 * The home screen's profile card: one chip per profile (a tap switches; while
 * connected the session restarts on the new one), a + that opens the profile
 * sheet, and the active profile's settings, which open Settings when tapped.
 */
@Composable
fun ProfileCard(
    state: ProfileState,
    o: CoreOptions,
    actions: ProfileActions,
    onOpenSettings: () -> Unit,
) {
    var sheet by remember { mutableStateOf(false) }
    val active = state.list.firstOrNull { it.id == state.activeId }

    DanCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_tune), null, tint = DanColors.BlueLight, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.profile_title), style = MaterialTheme.typography.labelLarge, color = DanColors.Muted, modifier = Modifier.weight(1f))
            if (state.manualHold) Badge(stringResource(R.string.profile_manual_badge), DanColors.BlueLight)
            else if (state.auto) Badge(stringResource(R.string.profile_auto_badge), DanColors.Emerald)
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            state.list.forEach { p -> Chip(p, p.id == state.activeId) { actions.select(p.id) } }
            Box(
                Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(DanColors.SurfaceHigh)
                    .border(1.dp, DanColors.Stroke, RoundedCornerShape(16.dp))
                    .clickable(role = Role.Button) { sheet = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_add), stringResource(R.string.profiles_title), tint = DanColors.BlueLight, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onOpenSettings)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringArrayResource(R.array.modes)[Mode.values().indexOf(o.mode)],
                    style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Ltr),
                    color = DanColors.Text,
                    modifier = Modifier.weight(1f),
                )
                // Why this profile is the active one, when automatic switching chose it.
                if (state.auto && active != null && active.trigger != Trigger.OFF && active.trigger == state.network) {
                    active.trigger.icon()?.let { Icon(painterResource(it), null, tint = DanColors.Emerald, modifier = Modifier.size(14.dp)) }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        stringResource(if (active.trigger == Trigger.WIFI) R.string.profile_on_wifi else R.string.profile_on_cell),
                        style = MaterialTheme.typography.labelMedium,
                        color = DanColors.Emerald,
                    )
                }
            }
            Text(summary(o), style = MaterialTheme.typography.bodySmall, color = DanColors.Muted, modifier = Modifier.padding(top = 2.dp))
        }
    }

    if (sheet) ProfilesSheet(state, actions) { sheet = false }
}

@Composable
private fun summary(o: CoreOptions): String {
    val scans = stringArrayResource(R.array.scans)
    val exits = stringArrayResource(R.array.exits)
    val psiphons = stringArrayResource(R.array.psiphons)
    val split = stringResource(R.string.profile_split)
    return buildList {
        add(scans[ScanMode.values().indexOf(o.scan)].substringBefore(" —"))
        if (o.exitLoc != ExitLoc.AUTO) add(exits[ExitLoc.values().indexOf(o.exitLoc)])
        if (o.psiphon != PsiphonMode.OFF) add(psiphons[PsiphonMode.values().indexOf(o.psiphon)].substringBefore(" ("))
        if (o.routing.hasDirect) add(split)
        if (o.peer.isNotBlank()) add(o.peer)
    }.joinToString("  ·  ")
}

@Composable
private fun Badge(text: String, color: Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = color,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

@Composable
private fun Chip(p: Profile, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .heightIn(min = 46.dp)
            .clip(shape)
            .background(if (selected) DanColors.Blue.copy(alpha = 0.18f) else DanColors.SurfaceHigh)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) DanColors.Blue else DanColors.Stroke, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        p.trigger.icon()?.let {
            Icon(painterResource(it), null, tint = if (selected) DanColors.BlueLight else DanColors.Muted, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            p.name,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
            color = if (selected) DanColors.Text else DanColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Every profile with its network, the automatic switch, and New profile. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfilesSheet(state: ProfileState, actions: ProfileActions, onDismiss: () -> Unit) {
    var editing by remember { mutableStateOf<Profile?>(null) }
    var creating by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = DanColors.Surface,
        contentColor = DanColors.Text,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
                .navigationBarsPadding(),
        ) {
            Text(stringResource(R.string.profiles_title), style = MaterialTheme.typography.titleLarge, color = DanColors.Text, modifier = Modifier.padding(start = 8.dp, bottom = 12.dp))
            state.list.forEach { p ->
                SheetRow(p, p.id == state.activeId, onSelect = { actions.select(p.id); onDismiss() }, onEdit = { editing = p })
                Spacer(Modifier.height(8.dp))
            }
            Spacer(Modifier.height(4.dp))
            SwitchRow(
                title = stringResource(R.string.profile_auto_switch),
                checked = state.auto,
                onChange = actions.setAuto,
                hint = stringResource(R.string.profile_auto_switch_hint),
            )
            Spacer(Modifier.height(8.dp))
            GhostButton(stringResource(R.string.profile_new), R.drawable.ic_add, { creating = true }, Modifier.fillMaxWidth(), height = 50.dp)
        }
    }
    editing?.let { p ->
        ProfileEditor(
            initial = p,
            isNew = false,
            takenNames = state.list.filter { it.id != p.id }.map { it.name },
            onSave = { name, trigger -> actions.edit(p.id, name, trigger); editing = null },
            onDelete = if (p.id == Profiles.MAIN) null else ({ actions.delete(p.id); editing = null }),
            onDismiss = { editing = null },
        )
    }
    if (creating) {
        ProfileEditor(
            initial = Profile("", "", Trigger.OFF),
            isNew = true,
            takenNames = state.list.map { it.name },
            onSave = { name, trigger -> actions.create(name, trigger); creating = false },
            onDelete = null,
            onDismiss = { creating = false },
        )
    }
}

@Composable
private fun SheetRow(p: Profile, selected: Boolean, onSelect: () -> Unit, onEdit: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) DanColors.Blue.copy(alpha = 0.16f) else DanColors.SurfaceHigh)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) DanColors.Blue else DanColors.Stroke, shape)
            .clickable(role = Role.RadioButton, onClick = onSelect)
            .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(DanColors.SurfaceHighest),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(p.trigger.icon() ?: R.drawable.ic_tune), null, tint = DanColors.BlueLight, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.name, style = MaterialTheme.typography.titleSmall, color = DanColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(
                    when (p.trigger) {
                        Trigger.WIFI -> R.string.trigger_wifi
                        Trigger.CELL -> R.string.trigger_cell
                        Trigger.OFF -> R.string.trigger_manual
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = DanColors.Muted,
            )
        }
        IconButton(onClick = onEdit) {
            Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.profile_edit_title), tint = DanColors.Muted, modifier = Modifier.size(18.dp))
        }
        RadioButton(
            selected = selected,
            onClick = onSelect,
            colors = RadioButtonDefaults.colors(selectedColor = DanColors.Blue, unselectedColor = DanColors.Faint),
        )
    }
}

@Composable
private fun ProfileEditor(
    initial: Profile,
    isNew: Boolean,
    takenNames: List<String>,
    onSave: (String, Trigger) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initial.name) }
    var trigger by remember { mutableStateOf(initial.trigger) }
    var confirmDelete by remember { mutableStateOf(false) }
    val duplicate = takenNames.any { it.trim().equals(name.trim(), ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DanColors.Surface,
        title = { Text(stringResource(if (isNew) R.string.profile_new else R.string.profile_edit_title), color = DanColors.Text) },
        text = {
            Column {
                DanField(name, { name = it.take(24) }, stringResource(R.string.profile_name_hint), label = stringResource(R.string.profile_name), technical = false)
                Text(stringResource(R.string.profile_use_on), style = MaterialTheme.typography.labelLarge, color = DanColors.TextSecondary, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
                Segmented(trigger) { trigger = it }
                if (duplicate) Hint(stringResource(R.string.profile_name_taken))
                Hint(stringResource(if (isNew) R.string.profile_new_hint else R.string.profile_trigger_hint))
                if (onDelete != null) {
                    TextButton(onClick = { confirmDelete = true }, modifier = Modifier.padding(top = 8.dp)) {
                        Text(stringResource(R.string.profile_delete), color = DanColors.Rose)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, trigger) }, enabled = name.isNotBlank() && !duplicate) {
                Text(stringResource(R.string.profile_save), color = DanColors.BlueLight)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.profile_cancel), color = DanColors.Muted) }
        },
    )
    if (confirmDelete && onDelete != null) {
        DeleteConfirm(initial.name, onConfirm = { confirmDelete = false; onDelete() }, onDismiss = { confirmDelete = false })
    }
}

@Composable
private fun Segmented(value: Trigger, onChange: (Trigger) -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(DanColors.SurfaceHigh).border(1.dp, DanColors.Stroke, shape).padding(4.dp),
    ) {
        listOf(Trigger.OFF to R.string.trigger_off, Trigger.WIFI to R.string.trigger_wifi, Trigger.CELL to R.string.trigger_cell).forEach { (t, label) ->
            val sel = t == value
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (sel) DanColors.Blue.copy(alpha = 0.22f) else Color.Transparent)
                    .clickable(role = Role.RadioButton) { onChange(t) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                t.icon()?.let {
                    Icon(painterResource(it), null, tint = if (sel) DanColors.BlueLight else DanColors.Muted, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = if (sel) DanColors.Text else DanColors.Muted, maxLines = 1)
            }
        }
    }
}


/** Delete needs its own confirmation: it removes the profile's settings and secrets. */
@Composable
private fun DeleteConfirm(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DanColors.Surface,
        title = { Text(stringResource(R.string.profile_delete_title, name), color = DanColors.Text) },
        text = { Text(stringResource(R.string.profile_delete_hint), color = DanColors.Muted) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.profile_delete), color = DanColors.Rose) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.profile_cancel), color = DanColors.Muted) }
        },
    )
}
