package com.hark.taghvim

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.hark.taghvim.data.Note
import com.hark.taghvim.data.Repo
import com.hark.taghvim.data.Store
import com.hark.taghvim.data.todayJdn
import com.hark.taghvim.ui.DayScreen
import com.hark.taghvim.ui.MainScreen
import com.hark.taghvim.ui.Neu
import com.hark.taghvim.ui.SettingsScreen
import com.hark.taghvim.ui.SettingsState

class MainActivity : ComponentActivity() {
    private val today = mutableLongStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        today.longValue = todayJdn()
        setContent { TaghvimApp(this, today.longValue) }
    }

    override fun onResume() {
        super.onResume()
        today.longValue = todayJdn()
    }

}

private enum class Screen { MAIN, DAY, SETTINGS }

@Composable
fun TaghvimApp(context: Context, today: Long, openDay: Long? = null) {
    val store = remember { Store(context) }
    var settingsVersion by remember { mutableStateOf(0) }
    val repo = remember(settingsVersion) { Repo.get(context).also { it.enabled = store.enabledSources() } }
    var selected by remember(today) { mutableLongStateOf(openDay ?: today) }
    var screen by remember { mutableStateOf(if (openDay != null) Screen.DAY else Screen.MAIN) }
    var weekMode by remember { mutableStateOf(false) }
    val notes = remember {
        mutableStateMapOf<Long, Note>().apply { store.noteDays().forEach { j -> store.note(j)?.let { put(j, it) } } }
    }
    var settings by remember {
        mutableStateOf(SettingsState(store.showAncient, store.showInternational))
    }

    BackHandler(screen != Screen.MAIN) { screen = Screen.MAIN }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Box(Modifier.fillMaxSize().background(Neu.bg)) {
            AnimatedContent(screen, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen") { s ->
                when (s) {
                    Screen.MAIN -> MainScreen(
                        repo = repo, today = today, selected = selected, weekMode = weekMode, notes = notes,
                        onSelect = { selected = it },
                        onOpenDay = { selected = it; screen = Screen.DAY },
                        onWeekMode = { weekMode = it },
                        onSettings = { screen = Screen.SETTINGS },
                    )
                    Screen.DAY -> DayScreen(
                        repo = repo, jdn = selected, today = today, note = notes[selected],
                        onNote = { n ->
                            store.setNote(selected, n)
                            val saved = store.note(selected)
                            if (saved == null) notes.remove(selected) else notes[selected] = saved
                        },
                        onBack = { screen = Screen.MAIN },
                        onPrev = { selected -= 1 },
                        onNext = { selected += 1 },
                    )
                    Screen.SETTINGS -> SettingsScreen(
                        state = settings,
                        onAncient = { store.showAncient = it; settings = settings.copyWith(ancient = it); settingsVersion++ },
                        onInternational = { store.showInternational = it; settings = settings.copyWith(international = it); settingsVersion++ },
                        onBack = { screen = Screen.MAIN },
                    )
                }
            }
        }
    }
}

private fun SettingsState.copyWith(
    ancient: Boolean = this.ancient, international: Boolean = this.international,
) = SettingsState(ancient, international)
