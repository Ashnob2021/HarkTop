package com.hark.dan.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hark.dan.R
import com.hark.dan.ui.components.StatusPill
import com.hark.dan.ui.home.HomeScreen
import com.hark.dan.ui.home.ProfileActions
import com.hark.dan.ui.home.titleOf
import com.hark.dan.ui.log.LogScreen
import com.hark.dan.ui.settings.SettingsActions
import com.hark.dan.ui.settings.SettingsScreen
import com.hark.dan.ui.theme.DanColors
import com.hark.dan.ui.theme.tint

private data class Tab(val label: Int, val icon: Int)

private val TABS = listOf(
    Tab(R.string.nav_home, R.drawable.ic_home),
    Tab(R.string.nav_settings, R.drawable.ic_tune),
    Tab(R.string.nav_log, R.drawable.ic_log),
)

/** The whole screen: a slim brand bar, three destinations, and a snackbar for short notes. */
@Composable
fun DanApp(vm: MainViewModel, version: String, onConnect: () -> Unit, onOpenVpnSettings: () -> Unit, initialTab: Int = 0) {
    val status by vm.status.collectAsStateWithLifecycle()
    val options by vm.options.collectAsStateWithLifecycle()
    val problem by vm.problem.collectAsStateWithLifecycle()
    val hop by vm.hopScan.collectAsStateWithLifecycle()
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val profileActions = remember(vm) {
        ProfileActions(vm::selectProfile, vm::createProfile, vm::editProfile, vm::deleteProfile, vm::setAutoSwitch)
    }
    var tab by rememberSaveable { mutableIntStateOf(initialTab) }
    val snackbar = remember { SnackbarHostState() }

    val pendingMessage by vm.message.collectAsStateWithLifecycle()
    LaunchedEffect(pendingMessage?.id) {
        val m = pendingMessage ?: return@LaunchedEffect
        snackbar.currentSnackbarData?.dismiss()
        snackbar.showSnackbar(m.text)
        vm.consumeMessage(m.id)
    }

    Box(Modifier.fillMaxSize().background(DanColors.background)) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = { TopBar(stringResource(titleOf(status.phase)), status.phase.tint()) },
            bottomBar = {
                NavigationBar(containerColor = DanColors.Ink.copy(alpha = 0.92f), tonalElevation = 0.dp) {
                    TABS.forEachIndexed { i, t ->
                        NavigationBarItem(
                            selected = tab == i,
                            onClick = { tab = i },
                            icon = { Icon(painterResource(t.icon), null, Modifier.size(22.dp)) },
                            label = { Text(stringResource(t.label), style = MaterialTheme.typography.labelMedium) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = DanColors.Text,
                                selectedTextColor = DanColors.Text,
                                indicatorColor = DanColors.Blue.copy(alpha = 0.28f),
                                unselectedIconColor = DanColors.Faint,
                                unselectedTextColor = DanColors.Faint,
                            ),
                        )
                    }
                }
            },
            snackbarHost = {
                SnackbarHost(snackbar) { d ->
                    Snackbar(d, containerColor = DanColors.SurfaceHighest, contentColor = DanColors.Text, shape = MaterialTheme.shapes.medium)
                }
            },
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                AnimatedContent(tab, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) }, label = "tab") { t ->
                    when (t) {
                        0 -> {
                            val usage by vm.usage.collectAsStateWithLifecycle()
                            HomeScreen(status, options, usage, problem, profiles, profileActions, onConnect, vm::resetUsage) { tab = 1 }
                        }
                        1 -> SettingsScreen(
                            o = options,
                            locked = !status.phase.isIdle,
                            problem = problem,
                            hopScan = hop,
                            version = version,
                            actions = SettingsActions(vm::update, vm::savePeer, vm::toggleHopScan, onOpenVpnSettings),
                        )
                        else -> {
                            val lines by vm.log.collectAsStateWithLifecycle()
                            LogScreen(lines, vm::copyLog, vm::clearLog)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Brand bar: a blue-to-cyan gradient tile with a white shield, and the name
 * in the same gradient. The status pill stays on the other side.
 */
@Composable
private fun TopBar(state: String, color: Color) {
    val brand = Brush.linearGradient(listOf(DanColors.Blue, DanColors.Cyan))
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(brand),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_shield),
                null,
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleLarge.copy(
                brush = Brush.horizontalGradient(listOf(DanColors.BlueLight, DanColors.Cyan)),
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                letterSpacing = 3.sp,
            ),
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        StatusPill(state, color)
    }
}
